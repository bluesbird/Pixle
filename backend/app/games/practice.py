import random
from dataclasses import dataclass, field
from io import BytesIO
from threading import Lock
from time import monotonic
from uuid import uuid4

from fastapi import Request
from fastapi.responses import Response as RawResponse
from PIL import Image
from sqlalchemy import select

from backend.app.catalogue import resolve_person
from backend.app.context import portrait_path, portrait_url
from backend.app.database import DailyPuzzle, Person
from backend.app.errors import ApiError, ErrorCode
from backend.app.games.rules import finish_status, level_outputs, visible_level
from backend.app.players.browser_sessions import player
from backend.app.schemas import GameOutput, GuessOutput, LevelOutput


PRACTICE_GRIDS = (8, 12, 24, 48, 96)
# Practice games live in memory, so they expire and each player keeps only a few.
PRACTICE_TTL_SECONDS = 24 * 60 * 60
PRACTICE_ROUNDS_PER_PLAYER = 20


@dataclass
class PracticeGame:
    id: str
    player_id: int
    target_id: str
    puzzle_id: str
    levels: list[LevelOutput]
    credits_url: str
    files: dict[str, bytes] = field(default_factory=dict)
    status: str = "playing"
    guesses_used: int = 0
    guesses: list[GuessOutput] = field(default_factory=list)
    # Request ID to the guessed person's ID, or None for a skip.
    requests: dict[str, str | None] = field(default_factory=dict)
    # monotonic() time of the start or of the last guess or skip.
    last_active: float = field(default_factory=lambda: monotonic())

    def expired(self, now):
        return now - self.last_active >= PRACTICE_TTL_SECONDS


class PracticeService:
    def __init__(self, context):
        self.context = context
        self.games: dict[str, PracticeGame] = {}
        self.lock = Lock()

    def _require_practice(self, existing_player, practice_id):
        game = self.games.get(practice_id)
        if game and game.expired(monotonic()):
            del self.games[practice_id]
            game = None
        if not game or game.player_id != existing_player.id:
            raise ApiError(404, ErrorCode.PRACTICE_NOT_FOUND, "Practice game not found")
        return game

    def _store(self, game):
        """Adds a game after dropping expired games and the player's least recently active ones."""
        with self.lock:
            now = monotonic()
            for practice_id in [key for key, other in self.games.items() if other.expired(now)]:
                del self.games[practice_id]
            own = sorted((other for other in self.games.values() if other.player_id == game.player_id),
                         key=lambda other: other.last_active)
            for other in own[:max(0, len(own) - PRACTICE_ROUNDS_PER_PLAYER + 1)]:
                del self.games[other.id]
            self.games[game.id] = game

    def _practice_output(self, session, state):
        return GameOutput(
            date=self.context.current_date(),
            puzzle_id=state.puzzle_id,
            mode="practice",
            practice_id=state.id,
            status=state.status,
            guesses_used=state.guesses_used,
            max_guesses=len(state.levels),
            level=visible_level(state.levels, state.guesses_used, state.status),
            levels=state.levels,
            guesses=state.guesses,
            credits_url=state.credits_url,
            portrait_url=portrait_url(self.context, state.target_id) if state.status != "playing" else None,
            target_name=session.get(Person, state.target_id).name if state.status != "playing" else None,
        )

    def _create_pixelated_practice(self, session, existing_player, source_puzzle, excluded_target):
        choices = list(session.scalars(select(Person.id)))
        if excluded_target is not None:
            choices = [person_id for person_id in choices if person_id != excluded_target]
        if not choices:
            raise ApiError(503, ErrorCode.PRACTICE_UNAVAILABLE, "No people are available for practice")
        target_id = random.choice(choices)
        practice_id = uuid4().hex
        puzzle_id = f"practice-{practice_id[:16]}"
        level_files = {}
        with Image.open(portrait_path(self.context, target_id)) as original:
            source = original.convert("RGB").resize((768, 768), Image.Resampling.LANCZOS)
            for index, grid in enumerate(PRACTICE_GRIDS, start=1):
                reduced = source.resize((grid, grid), Image.Resampling.BILINEAR)
                blocky = reduced.resize((768, 768), Image.Resampling.NEAREST)
                output = BytesIO()
                blocky.save(output, "JPEG", quality=94, subsampling=0)
                filename = f"level-{index:02d}.jpg"
                level_files[filename] = output.getvalue()
        levels = [
            LevelOutput(
                level=index, grid=grid, width=768, height=768,
                url=f"/api/practice/{practice_id}/level-{index:02d}.jpg"
            )
            for index, grid in enumerate(PRACTICE_GRIDS, start=1)
        ]
        game = PracticeGame(
            id=practice_id, player_id=existing_player.id, target_id=target_id,
            puzzle_id=puzzle_id, levels=levels,
            credits_url=f"/puzzles/{source_puzzle.puzzle_id}/credits.md" if source_puzzle else "/api/people",
            files=level_files,
        )
        self._store(game)
        return game

    def _create_mosaic_practice(self, existing_player, target_id, puzzle_id):
        practice_id = uuid4().hex
        levels = level_outputs(puzzle_id, self.context.levels[puzzle_id])
        game = PracticeGame(
            id=practice_id, player_id=existing_player.id, target_id=target_id,
            puzzle_id=puzzle_id, levels=levels, credits_url=f"/puzzles/{puzzle_id}/credits.md",
        )
        self._store(game)
        return game

    def start_practice_pixelated(self, request: Request, session):
        existing_player = player(session, request)
        current = session.get(DailyPuzzle, self.context.current_date())
        source_puzzle = current or session.scalar(select(DailyPuzzle).order_by(DailyPuzzle.date.desc()))
        state = self._create_pixelated_practice(
            session, existing_player, source_puzzle, current.target_id if current else None
        )
        return self._practice_output(session, state)

    def start_practice_mosaic(self, request: Request, session):
        existing_player = player(session, request)
        current = session.get(DailyPuzzle, self.context.current_date())
        catalogue = set(session.scalars(select(Person.id)))
        if current:
            catalogue.discard(current.target_id)
        choices = [(target_id, puzzle_id) for target_id, puzzle_id in self.context.targets.items()
                   if target_id in catalogue]
        if not choices:
            raise ApiError(404, ErrorCode.PRACTICE_UNAVAILABLE, "No mosaic puzzle is available for practice")
        state = self._create_mosaic_practice(existing_player, *random.choice(choices))
        return self._practice_output(session, state)

    def get_practice(self, practice_id: str, request: Request, session):
        existing_player = player(session, request)
        with self.lock:
            state = self._require_practice(existing_player, practice_id)
        return self._practice_output(session, state)

    def submit_practice_guess(self, practice_id: str, body, request: Request, session):
        existing_player = player(session, request)
        person = resolve_person(session, body.guess)
        with self.lock:
            state = self._require_practice(existing_player, practice_id)
            request_id = str(body.request_id)
            if request_id in state.requests:
                if state.requests[request_id] != person.id:
                    raise ApiError(409, ErrorCode.REQUEST_ID_REUSED, "Request ID was already used for a different guess")
                return self._practice_output(session, state)
            if state.status != "playing":
                raise ApiError(409, ErrorCode.GAME_FINISHED, "This practice game is already finished")
            if person.id in state.requests.values():
                raise ApiError(409, ErrorCode.ALREADY_GUESSED, "This person has already been guessed")
            state.guesses_used += 1
            correct = person.id == state.target_id
            state.guesses.append(GuessOutput(
                number=state.guesses_used, skipped=False, name=person.name, correct=correct
            ))
            state.requests[request_id] = person.id
            state.last_active = monotonic()
            state.status = finish_status(state.guesses_used, len(state.levels), correct)
        return self._practice_output(session, state)

    def skip_practice_guess(self, practice_id: str, body, request: Request, session):
        existing_player = player(session, request)
        with self.lock:
            state = self._require_practice(existing_player, practice_id)
            request_id = str(body.request_id)
            if request_id in state.requests:
                if state.requests[request_id] is not None:
                    raise ApiError(409, ErrorCode.REQUEST_ID_REUSED, "Request ID was already used for a guess")
                return self._practice_output(session, state)
            if state.status != "playing":
                raise ApiError(409, ErrorCode.GAME_FINISHED, "This practice game is already finished")
            state.guesses_used += 1
            state.guesses.append(GuessOutput(
                number=state.guesses_used, skipped=True, correct=False
            ))
            state.requests[request_id] = None
            state.last_active = monotonic()
            state.status = finish_status(state.guesses_used, len(state.levels), False)
        return self._practice_output(session, state)

    def practice_level(self, practice_id: str, level: int, request: Request, session):
        existing_player = player(session, request)
        with self.lock:
            state = self._require_practice(existing_player, practice_id)
            if level < 1 or level > len(state.levels):
                raise ApiError(404, ErrorCode.IMAGE_NOT_FOUND, "Practice level not found")
            filename = f"level-{level:02d}.jpg"
            data = state.files.get(filename)
            if data is None:
                raise ApiError(404, ErrorCode.IMAGE_NOT_FOUND, "Practice level not found")
        return RawResponse(content=data, media_type="image/jpeg")
