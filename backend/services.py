import hashlib
import json
import os
import secrets
from dataclasses import dataclass, field
from datetime import date
from functools import cache
from pathlib import Path

from fastapi import Request, Response
from sqlalchemy import select
from sqlalchemy.orm import Session

from backend.catalogue import person_aliases, verified_levels
from backend.database import BrowserSession, DailyPuzzle, Person, Player
from backend.errors import ApiError, ErrorCode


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


def player(session, request: Request, lock=False):
    token = request.cookies.get(COOKIE, "")
    if len(token) != 43:
        raise ApiError(401, ErrorCode.SESSION_REQUIRED, "Create an anonymous session first")
    query = (select(Player).join(BrowserSession, BrowserSession.anonymous_player_id == Player.id)
             .where(BrowserSession.token_hash == _hash_token(token)))
    if lock:
        query = query.with_for_update(of=Player)
    existing = session.scalar(query)
    if existing is None:
        raise ApiError(401, ErrorCode.SESSION_REQUIRED, "Anonymous session is invalid")
    return existing


def create_session(context: AppContext, request: Request, response: Response, session):
    if request.cookies.get(COOKIE):
        player(session, request)
        return {"status": "ready"}
    token = secrets.token_urlsafe(32)
    new_player = Player()
    session.add(new_player)
    session.flush()
    session.add(BrowserSession(token_hash=_hash_token(token), anonymous_player_id=new_player.id))
    session.commit()
    response.set_cookie(COOKIE, token, max_age=31536000, httponly=True,
                        secure=context.secure_cookie, samesite="lax", path="/api")
    return {"status": "ready"}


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
