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
from fastapi import Request
from fastapi.responses import RedirectResponse
from google.auth.exceptions import GoogleAuthError
from google.auth.transport.requests import Request as GoogleTransport
from google.oauth2 import id_token
from sqlalchemy import delete, select, update
from sqlalchemy.exc import IntegrityError

from backend.app.context import AppContext
from backend.app.database import BrowserSession, Game, Guess, LinkedIdentity, Player, Score
from backend.app.errors import ApiError, ErrorCode
from backend.app.players.browser_sessions import (
    browser_session, create_browser_session, set_session_cookie, signed_in_player,
)
from backend.app.players.usernames import assign_random_username


LOGGER = logging.getLogger(__name__)
PROVIDER = "google"
AUTHORIZATION_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
GOOGLE_TIMEOUT_SECONDS = 10
CALLBACK_PATH = "/api/sign-in/google/callback"
STATE_COOKIE = "pixle_sign_in_state"
STATE_COOKIE_PATH = "/api/sign-in"
STATE_MAX_AGE_SECONDS = 600


class GoogleSignIn:
    """The only code that talks to Google: the authorization code flow with PKCE, scope openid."""

    def __init__(self, client_id, client_secret, redirect_uri):
        self.client_id = client_id
        self.client_secret = client_secret
        self.redirect_uri = redirect_uri

    def authorization_url(self, state: str, code_challenge: str) -> str:
        return AUTHORIZATION_ENDPOINT + "?" + urlencode({
            "client_id": self.client_id, "redirect_uri": self.redirect_uri, "response_type": "code",
            "scope": "openid", "state": state, "code_challenge": code_challenge, "code_challenge_method": "S256",
        })

    def verified_subject(self, code: str, code_verifier: str) -> str:
        """Redeems the code and returns the subject (Google's account ID) of the verified ID token."""
        try:
            response = requests.post(TOKEN_ENDPOINT, data={
                "grant_type": "authorization_code", "code": code, "code_verifier": code_verifier,
                "client_id": self.client_id, "client_secret": self.client_secret, "redirect_uri": self.redirect_uri,
            }, timeout=GOOGLE_TIMEOUT_SECONDS)
            response.raise_for_status()
            claims = id_token.verify_oauth2_token(response.json()["id_token"], GoogleTransport(),
                                                  audience=self.client_id, clock_skew_in_seconds=10)
            return claims["sub"]
        except (requests.RequestException, GoogleAuthError, ValueError, KeyError, TypeError) as error:
            # Only the class: the message can contain the code or the token.
            LOGGER.warning("Google sign-in failed with %s", type(error).__name__)
            raise ApiError(400, ErrorCode.SIGN_IN_FAILED, "Google sign-in failed") from None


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
        """Sends the browser to Google, after giving it a browser session if it has no valid one."""
        state, verifier = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
        response = RedirectResponse(self._google().authorization_url(state, _code_challenge(verifier)), status_code=303)
        try:
            browser_session(session, request)
        except ApiError:
            create_browser_session(self.context, session, response)
        response.set_cookie(STATE_COOKIE, f"{state}.{verifier}", max_age=STATE_MAX_AGE_SECONDS, httponly=True,
                            secure=self.context.secure_cookie, samesite="lax", path=STATE_COOKIE_PATH)
        return response

    @_redirect_errors
    def callback(self, request: Request, session, code, state, error):
        """Signs the browser in with the linked identity Google verified, then rotates its token."""
        if error is not None:
            return self._finish("/")
        google = self._google()
        saved_state, _, verifier = request.cookies.get(STATE_COOKIE, "").partition(".")
        if not (code and state and verifier and secrets.compare_digest(saved_state.encode(), state.encode())):
            raise ApiError(400, ErrorCode.SIGN_IN_FAILED, "Sign-in state is missing or does not match")
        subject = google.verified_subject(code, verifier)
        browser = browser_session(session, request, lock=True)
        identity = session.get(LinkedIdentity, (PROVIDER, subject))
        try:
            if identity is None:
                self._claim(session, browser, subject)
            else:
                self._switch(session, browser, identity.player_id)
            response = self._finish("/?signed_in=new" if identity is None else "/")
            browser.token_hash = set_session_cookie(self.context, response)
            session.commit()
        except IntegrityError:
            # Another sign-in changed the same players first.
            session.rollback()
            raise ApiError(409, ErrorCode.SIGN_IN_FAILED, "Sign-in conflicted with another sign-in") from None
        return response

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
        browser_session(session, request).signed_in_player_id = None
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
        session.execute(update(BrowserSession).where(BrowserSession.signed_in_player_id == deleted.id)
                        .values(signed_in_player_id=None))
        session.delete(deleted)
        session.commit()
