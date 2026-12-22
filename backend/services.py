import hashlib
import json
import os
import secrets
from dataclasses import dataclass, field
from datetime import date
from functools import cache
from pathlib import Path

from fastapi import Request, Response
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from backend.catalogue import person_aliases, verified_levels
from backend.database import BrowserSession, DailyPuzzle, Person, Player
from backend.errors import ApiError, ErrorCode
from backend.schemas import SessionOutput


COOKIE = "pixle_session"


@dataclass
class AppContext:
    current_date: object
    secure_cookie: bool
    portraits: dict[str, Path]
    people_records: dict[str, dict]
    targets: dict[str, str]
    target_ids: list[str]
    cycle_seed: str
    cycle_start_date: date | None
    levels: dict[str, list[dict]]  # Puzzle ID to the verified manifest levels of each target's puzzle.
    cycle_cache: dict[int, list[str]] = field(default_factory=dict)


def resolve_secure_cookie(secure_cookie):
    if secure_cookie is not None:
        return secure_cookie
    setting = os.environ.get("COOKIE_SECURE", "true").lower()
    if setting not in ("true", "false"):
        raise ValueError("COOKIE_SECURE must be true or false")
    return setting == "true"


@cache
def _load_targets(root: Path):
    """Reads the target map and verifies every target's puzzle files, once per process."""
    targets_path = root / "puzzles" / "private" / "targets.json"
    targets = json.loads(targets_path.read_text(encoding="utf-8"))["targets"]
    if not targets:
        raise ValueError("targets.json must contain at least one puzzle target")
    levels = {}
    for target_id, puzzle_id in targets.items():
        private, levels[puzzle_id] = verified_levels(root / "puzzles", puzzle_id)
        if private["target"]["id"] != target_id:
            raise ValueError(f"Puzzle {puzzle_id} does not show {target_id}")
    return targets, levels


def load_context(root: Path, current_date, secure_cookie):
    metadata_path = root / "people" / "metadata.json"
    metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
    targets, levels = _load_targets(root)
    image_directory = (root / "people" / metadata["image_directory"]).resolve()
    portraits = {
        person["id"]: (image_directory / person["filename"]).resolve()
        for person in metadata["people"]
    }
    cycle_start_override = os.environ.get("PUZZLE_CYCLE_START_DATE")
    cycle_start_date = date.fromisoformat(cycle_start_override) if cycle_start_override else None
    return AppContext(
        current_date=current_date,
        secure_cookie=secure_cookie,
        portraits=portraits,
        people_records={person["id"]: person for person in metadata["people"]},
        targets=targets,
        target_ids=sorted(targets),
        cycle_seed=os.environ.get("PUZZLE_CYCLE_SEED", "pixle-cycle-v1"),
        cycle_start_date=cycle_start_date,
        levels=levels,
    )


def session_dependency_factory(database):
    def session_dependency():
        with Session(database) as session:
            yield session

    return session_dependency


def _hash_token(token):
    return hashlib.sha256(token.encode()).hexdigest()


def _cookie_token_hash(request: Request):
    token = request.cookies.get(COOKIE, "")
    if len(token) != 43:
        raise ApiError(401, ErrorCode.SESSION_REQUIRED, "Create a browser session first")
    return _hash_token(token)


def browser_session(session, request: Request, lock=False) -> BrowserSession:
    query = select(BrowserSession).where(BrowserSession.token_hash == _cookie_token_hash(request))
    if lock:
        query = query.with_for_update()
    existing = session.scalar(query)
    if existing is None:
        raise ApiError(401, ErrorCode.SESSION_REQUIRED, "Browser session is invalid")
    return existing


def player(session, request: Request, lock=False):
    """The player this request plays as: the signed-in player if there is one, else the anonymous player."""
    current_player_id = func.coalesce(BrowserSession.signed_in_player_id, BrowserSession.anonymous_player_id)
    query = (select(Player).join(BrowserSession, Player.id == current_player_id)
             .where(BrowserSession.token_hash == _cookie_token_hash(request)))
    if lock:
        query = query.with_for_update(of=Player)
    existing = session.scalar(query)
    if existing is None:
        raise ApiError(401, ErrorCode.SESSION_REQUIRED, "Browser session is invalid")
    return existing


def signed_in_player(session, request: Request, lock=False) -> Player:
    """The player this browser is signed in as. An anonymous player gets SIGN_IN_REQUIRED."""
    signed_in_player_id = browser_session(session, request).signed_in_player_id
    if signed_in_player_id is None:
        raise ApiError(403, ErrorCode.SIGN_IN_REQUIRED, "Sign in first")
    return session.get(Player, signed_in_player_id, with_for_update=lock)


def set_session_cookie(context: AppContext, response: Response):
    """Sets a new random token as the session cookie and returns the hash to store for it."""
    token = secrets.token_urlsafe(32)
    response.set_cookie(COOKIE, token, max_age=31536000, httponly=True,
                        secure=context.secure_cookie, samesite="lax", path="/api")
    return _hash_token(token)


def create_browser_session(context: AppContext, session, response: Response):
    """Gives the browser a new browser session with a new anonymous player."""
    anonymous_player = Player()
    session.add(anonymous_player)
    session.flush()
    session.add(BrowserSession(token_hash=set_session_cookie(context, response),
                               anonymous_player_id=anonymous_player.id))
    session.commit()


def create_session(context: AppContext, request: Request, response: Response, session):
    if not request.cookies.get(COOKIE):
        create_browser_session(context, session, response)
        return SessionOutput(status="ready", signed_in=False, username=None)
    signed_in_player_id = browser_session(session, request).signed_in_player_id
    if signed_in_player_id is None:
        return SessionOutput(status="ready", signed_in=False, username=None)
    return SessionOutput(status="ready", signed_in=True, username=session.get(Player, signed_in_player_id).username)


def portrait_path(context: AppContext, person_id):
    path = context.portraits.get(person_id)
    if path is None or not path.exists():
        raise ApiError(404, ErrorCode.IMAGE_NOT_FOUND, "Portrait not found")
    return path


def portrait_url(context: AppContext, person_id):
    if person_id not in context.portraits:
        raise ApiError(404, ErrorCode.IMAGE_NOT_FOUND, "Portrait is not available")
    return f"/api/people/{person_id}/portrait"


def ensure_catalogue_seeded(session, context: AppContext):
    seeded = set(session.scalars(select(Person.id)))
    missing_people = [person_id for person_id in context.target_ids if person_id not in seeded]
    if not missing_people:
        return
    for person_id in missing_people:
        record = context.people_records[person_id]
        session.add(Person(id=record["id"], name=record["name"], aliases=person_aliases(record)))
    session.flush()
