"""Player sessions: the session cookie, and which player a request plays as."""

import hashlib
import secrets

from fastapi import Request, Response
from sqlalchemy import func, select

from backend.app.context import AppContext
from backend.app.database import Player, PlayerSession
from backend.app.errors import ApiError, ErrorCode
from backend.app.schemas import SessionOutput


COOKIE = "pixle_session"


def _hash_token(token):
    return hashlib.sha256(token.encode()).hexdigest()


def cookie_token_hash(request: Request):
    token = request.cookies.get(COOKIE, "")
    if len(token) != 43:
        raise ApiError(401, ErrorCode.SESSION_REQUIRED, "Create a player session first")
    return _hash_token(token)


def player_session(session, request: Request, lock=False) -> PlayerSession:
    query = select(PlayerSession).where(PlayerSession.token_hash == cookie_token_hash(request))
    if lock:
        query = query.with_for_update()
    existing = session.scalar(query)
    if existing is None:
        raise ApiError(401, ErrorCode.SESSION_REQUIRED, "Player session is invalid")
    return existing


def player(session, request: Request, lock=False):
    """The player this request plays as: the signed-in player if there is one, else the anonymous player."""
    current_player_id = func.coalesce(PlayerSession.signed_in_player_id, PlayerSession.anonymous_player_id)
    query = (select(Player).join(PlayerSession, Player.id == current_player_id)
             .where(PlayerSession.token_hash == cookie_token_hash(request)))
    if lock:
        query = query.with_for_update(of=Player)
    existing = session.scalar(query)
    if existing is None:
        raise ApiError(401, ErrorCode.SESSION_REQUIRED, "Player session is invalid")
    return existing


def signed_in_player(session, request: Request, lock=False) -> Player:
    """The player this browser is signed in as. An anonymous player gets SIGN_IN_REQUIRED."""
    signed_in_player_id = player_session(session, request).signed_in_player_id
    if signed_in_player_id is None:
        raise ApiError(403, ErrorCode.SIGN_IN_REQUIRED, "Sign in first")
    return session.get(Player, signed_in_player_id, with_for_update=lock)


def set_session_cookie(context: AppContext, response: Response):
    """Sets a new random token as the session cookie and returns the hash to store for it."""
    token = secrets.token_urlsafe(32)
    response.set_cookie(COOKIE, token, max_age=31536000, httponly=True,
                        secure=context.secure_cookie, samesite="lax", path="/api")
    return _hash_token(token)


def create_player_session(context: AppContext, session, response: Response):
    """Gives the browser a new player session with a new anonymous player."""
    anonymous_player = Player()
    session.add(anonymous_player)
    session.flush()
    session.add(PlayerSession(token_hash=set_session_cookie(context, response),
                              anonymous_player_id=anonymous_player.id))
    session.commit()


def session_output(session, existing: PlayerSession):
    if existing.signed_in_player_id is None:
        return SessionOutput(status="ready", signed_in=False, username=None)
    username = session.get(Player, existing.signed_in_player_id).username
    return SessionOutput(status="ready", signed_in=True, username=username)


def create_session(context: AppContext, request: Request, response: Response, session):
    if not request.cookies.get(COOKIE):
        create_player_session(context, session, response)
        return SessionOutput(status="ready", signed_in=False, username=None)
    return session_output(session, player_session(session, request))
