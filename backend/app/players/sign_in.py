"""Sign-in with Google, sign-out and deleting an account. docs/adr/0001-sign-in-switches-player.md explains the
player rules."""

import base64
import hashlib
import logging
import os
import secrets
from functools import wraps
from urllib.parse import urlencode

import requests
from fastapi import Request, Response
from fastapi.responses import RedirectResponse
from google.auth.exceptions import GoogleAuthError
from google.auth.transport.requests import Request as GoogleTransport
from google.oauth2 import id_token
from sqlalchemy import delete, select, update
from sqlalchemy.exc import IntegrityError

from backend.app.context import AppContext
from backend.app.database import Game, Guess, LinkedIdentity, Player, PlayerSession, Score
from backend.app.errors import ApiError, ErrorCode
from backend.app.players.player_sessions import (
    cookie_token_hash, create_player_session, player_session, session_output, set_session_cookie, signed_in_player,
)
from backend.app.players.usernames import assign_random_username
from backend.app.schemas import SignInOutput


LOGGER = logging.getLogger(__name__)
PROVIDER = "google"
AUTHORIZATION_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
GOOGLE_TIMEOUT_SECONDS = 10
CALLBACK_PATH = "/api/sign-in/google/callback"
STATE_COOKIE = "pixle_sign_in_state"
STATE_COOKIE_PATH = "/api/sign-in"
STATE_MAX_AGE_SECONDS = 600


def _google_error(error):
    # Only the class: the message can contain the code or the token.
    LOGGER.warning("Google sign-in failed with %s", type(error).__name__)
    return ApiError(400, ErrorCode.SIGN_IN_FAILED, "Google sign-in failed")


class GoogleSignIn:
    """The only code that talks to Google: the authorization code flow with PKCE, scope openid, for the website,
    and verifying the ID tokens that the Android app gets from Google itself."""

    def __init__(self, client_id, client_secret, redirect_uri):
        self.client_id = client_id
        self.client_secret = client_secret
        self.redirect_uri = redirect_uri

    def authorization_url(self, state: str, code_challenge: str) -> str:
        return AUTHORIZATION_ENDPOINT + "?" + urlencode({
            "client_id": self.client_id, "redirect_uri": self.redirect_uri, "response_type": "code",
            "scope": "openid", "state": state, "code_challenge": code_challenge, "code_challenge_method": "S256",
        })

    def _verified_claims(self, token):
        return id_token.verify_oauth2_token(token, GoogleTransport(), audience=self.client_id,
                                            clock_skew_in_seconds=10)

    def verified_subject(self, code: str, code_verifier: str) -> str:
        """Redeems the code and returns the subject (Google's account ID) of the verified ID token."""
        try:
            response = requests.post(TOKEN_ENDPOINT, data={
                "grant_type": "authorization_code", "code": code, "code_verifier": code_verifier,
                "client_id": self.client_id, "client_secret": self.client_secret, "redirect_uri": self.redirect_uri,
            }, timeout=GOOGLE_TIMEOUT_SECONDS)
            response.raise_for_status()
            return self._verified_claims(response.json()["id_token"])["sub"]
        except (requests.RequestException, GoogleAuthError, ValueError, KeyError, TypeError) as error:
            raise _google_error(error) from None

    def verified_id_token_subject(self, token: str, nonce: str) -> str:
        """Returns the subject of an ID token, which must have been issued for this nonce."""
        try:
            claims = self._verified_claims(token)
            if claims["nonce"] != nonce:
                raise ValueError("The ID token has another nonce")
            return claims["sub"]
        except (GoogleAuthError, ValueError, KeyError) as error:
            raise _google_error(error) from None


def google_sign_in_from_environment():
    """GoogleSignIn configured from GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET and PUBLIC_URL, or None if none is set."""
    settings = [os.environ.get(name) for name in ("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET", "PUBLIC_URL")]
    if not any(settings):
        return None
    if not all(settings):
        raise ValueError("Set all of GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET and PUBLIC_URL, or none of them")
    client_id, client_secret, public_url = settings
    return GoogleSignIn(client_id, client_secret, public_url.rstrip("/") + CALLBACK_PATH)


def _code_challenge(verifier):
    """PKCE's S256 challenge: the unpadded base64url SHA-256 of the verifier."""
    return base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()


def _redirect_errors(method):
    """The browser navigates to the sign-in routes, so they answer an ApiError with a redirect, never JSON."""
    @wraps(method)
    def redirect_errors(service, *args):
        try:
            return method(service, *args)
        except ApiError as error:
            return service._finish(f"/?sign_in_error={error.code}")
    return redirect_errors


class SignInService:
    def __init__(self, context: AppContext, google: GoogleSignIn | None):
        self.context = context
        self.google = google

    def _google(self):
        if self.google is None:
            raise ApiError(503, ErrorCode.SIGN_IN_UNAVAILABLE, "Sign-in is not configured")
        return self.google

    def _finish(self, location):
        """A redirect that ends a sign-in attempt. Its state works only once, so the state cookie goes."""
        response = RedirectResponse(location, status_code=303)
        response.delete_cookie(STATE_COOKIE, path=STATE_COOKIE_PATH, secure=self.context.secure_cookie, httponly=True)
        return response

    @_redirect_errors
    def start(self, request: Request, session):
        """Sends the browser to Google, after giving it a player session if it has no valid one."""
        state, verifier = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
        response = RedirectResponse(self._google().authorization_url(state, _code_challenge(verifier)), status_code=303)
        try:
            player_session(session, request)
        except ApiError:
            create_player_session(self.context, session, response)
        response.set_cookie(STATE_COOKIE, f"{state}.{verifier}", max_age=STATE_MAX_AGE_SECONDS, httponly=True,
                            secure=self.context.secure_cookie, samesite="lax", path=STATE_COOKIE_PATH)
        return response

    @_redirect_errors
    def callback(self, request: Request, session, code, state, error):
        """Signs the browser in after Google redirected it back."""
        if error is not None:
            return self._finish("/")
        google = self._google()
        saved_state, _, verifier = request.cookies.get(STATE_COOKIE, "").partition(".")
        if not (code and state and verifier and secrets.compare_digest(saved_state.encode(), state.encode())):
            raise ApiError(400, ErrorCode.SIGN_IN_FAILED, "Sign-in state is missing or does not match")
        subject = google.verified_subject(code, verifier)
        response = self._finish("/")
        if self._sign_in(request, response, session, subject).first_sign_in:
            response.headers["location"] = "/?signed_in=new"
        return response

    def sign_in_with_id_token(self, request: Request, response: Response, session, token):
        """Signs an app installation in. The nonce ties the ID token to its current session cookie, which signing in
        replaces, so an ID token works once and only for the installation that asked for it."""
        subject = self._google().verified_id_token_subject(token, nonce=cookie_token_hash(request))
        return self._sign_in(request, response, session, subject)

    def _sign_in(self, request, response, session, subject):
        """Signs the player session in with the linked identity Google verified, then rotates its token."""
        browser = player_session(session, request, lock=True)
        identity = session.get(LinkedIdentity, (PROVIDER, subject))
        try:
            if identity is None:
                self._claim(session, browser, subject)
            else:
                self._switch(session, browser, identity.player_id)
            browser.token_hash = set_session_cookie(self.context, response)
            session.commit()
        except IntegrityError:
            # Another sign-in changed the same players first.
            session.rollback()
            raise ApiError(409, ErrorCode.SIGN_IN_FAILED, "Sign-in conflicted with another sign-in") from None
        return SignInOutput(**session_output(session, browser).model_dump(), first_sign_in=identity is None)

    def _claim(self, session, browser, subject):
        """A new linked identity claims the browser's anonymous player, and the browser gets a new one."""
        claimed = session.get(Player, browser.anonymous_player_id)
        session.add(LinkedIdentity(provider=PROVIDER, subject=subject, player_id=claimed.id))
        assign_random_username(session, claimed)
        anonymous_player = Player()
        session.add(anonymous_player)
        session.flush()
        browser.signed_in_player_id = claimed.id
        browser.anonymous_player_id = anonymous_player.id

    def _switch(self, session, browser, player_id):
        """A known linked identity switches the browser to its player, who takes the anonymous player's game of
        today if they have none. Otherwise a player could learn the target anonymously and replay it signed in."""
        browser.signed_in_player_id = player_id
        today = self.context.current_date()
        if session.scalar(select(Game.id).where(Game.player_id == player_id, Game.puzzle_date == today)) is None:
            session.execute(update(Game).where(Game.player_id == browser.anonymous_player_id,
                                               Game.puzzle_date == today).values(player_id=player_id))

    def sign_out(self, request: Request, session):
        """The browser plays as its anonymous player again. The token stays, since it now reaches less."""
        player_session(session, request).signed_in_player_id = None
        session.commit()

    def delete_account(self, request: Request, session):
        """Deletes the signed-in player with their games, linked identity and username. Every browser signed in as
        them plays as its anonymous player again. The lock makes guesses and sign-ins of that player wait."""
        deleted = signed_in_player(session, request, lock=True)
        game_ids = select(Game.id).where(Game.player_id == deleted.id)
        session.execute(delete(Score).where(Score.game_id.in_(game_ids)))
        session.execute(delete(Guess).where(Guess.game_id.in_(game_ids)))
        session.execute(delete(Game).where(Game.player_id == deleted.id))
        session.execute(delete(LinkedIdentity).where(LinkedIdentity.player_id == deleted.id))
        session.execute(update(PlayerSession).where(PlayerSession.signed_in_player_id == deleted.id)
                        .values(signed_in_player_id=None))
        session.delete(deleted)
        session.commit()
