import hashlib
import random
import secrets
from datetime import date

from fastapi import Request, Response
from fastapi.responses import FileResponse
from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError

from backend.catalogue import resolve_person
from backend.database import DailyPuzzle, Game, Guess, Person, Player, Score
from backend.errors import ApiError, ErrorCode
from backend.rules import finish_status, level_outputs, visible_level, win_streak
from backend.schemas import GameOutput, GuessOutput, PersonOutput, DailyRecordOutput
from backend.services import COOKIE, ensure_catalogue_seeded, player, portrait_path, portrait_url


def _scheduled_target(context, start, puzzle_date):
    """The target for a date in the shuffled cycles of all targets that begin on `start`."""
    cycle, index = divmod((puzzle_date - start).days, len(context.target_ids))
    order = context.cycle_cache.get(cycle)
    if order is None:
        order = context.target_ids.copy()
        random.Random(f"{context.cycle_seed}:{cycle}").shuffle(order)
        context.cycle_cache[cycle] = order
    return order[index]


class DailyService:
    def __init__(self, context):
        self.context = context

    def _puzzle_for(self, session, puzzle_date):
        if puzzle_date > self.context.current_date():
            raise ApiError(404, ErrorCode.PUZZLE_NOT_FOUND, "Puzzle not available")
        puzzle = session.get(DailyPuzzle, puzzle_date) or self._create_scheduled_puzzle(session, puzzle_date)
        if puzzle is None:
            raise ApiError(404, ErrorCode.PUZZLE_NOT_FOUND, "No puzzle configured for this date")
        return puzzle

    def _create_scheduled_puzzle(self, session, puzzle_date):
        """Inserts the scheduled puzzle for a date, or returns None before the first cycle starts."""
        ensure_catalogue_seeded(session, self.context)
        start = (self.context.cycle_start_date or session.scalar(select(func.min(DailyPuzzle.date)))
                 or puzzle_date)
        if puzzle_date < start:
            return None
        target_id = _scheduled_target(self.context, start, puzzle_date)
        puzzle_id = self.context.targets[target_id]
        levels = self.context.levels[puzzle_id]
        try:
            with session.begin_nested():
                session.add(DailyPuzzle(date=puzzle_date, puzzle_id=puzzle_id, target_id=target_id, levels=levels))
                session.flush()
        except IntegrityError:
            # Another request inserted the same date first.
            if session.get(DailyPuzzle, puzzle_date) is None:
                raise
        return session.get(DailyPuzzle, puzzle_date)

    def _game_output(self, session, puzzle, game):
        guesses_used = game.guesses_used if game else 0
        status = game.status if game else "playing"
        levels = level_outputs(puzzle.puzzle_id, puzzle.levels)
        maximum = len(levels)
        level = visible_level(levels, guesses_used, status)
        guesses = []
        if game:
            rows = session.execute(
                select(Guess, Person).outerjoin(Person, Guess.person_id == Person.id)
                .where(Guess.game_id == game.id).order_by(Guess.number)
            )
            guesses = [
                GuessOutput(number=guess.number, skipped=person is None,
                            name=None if person is None else person.name,
                            correct=guess.person_id == puzzle.target_id)
                for guess, person in rows
            ]
        saved = session.get(Score, game.id) if game else None
        return GameOutput(
            date=puzzle.date, puzzle_id=puzzle.puzzle_id, status=status,
            mode="daily",
            guesses_used=guesses_used, max_guesses=maximum,
            level=level, levels=levels,
            guesses=guesses, credits_url=f"/puzzles/{puzzle.puzzle_id}/credits.md",
            portrait_url=portrait_url(self.context, puzzle.target_id) if status != "playing" else None,
            score=saved.score if saved else None,
            target_name=session.get(Person, puzzle.target_id).name if status != "playing" else None,
        )

    def retrieve(self, puzzle_date, request, session):
        existing_player = player(session, request)
        puzzle = self._puzzle_for(session, puzzle_date)
        game = session.scalar(select(Game).where(
            Game.player_id == existing_player.token_hash, Game.puzzle_date == puzzle_date
        ))
        output = self._game_output(session, puzzle, game)
        session.commit()
        return output

    def create_session(self, request: Request, response: Response, session):
        token = request.cookies.get(COOKIE)
        if token:
            player(session, request)
            return {"status": "ready"}
        token = secrets.token_urlsafe(32)
        session.add(Player(token_hash=hashlib.sha256(token.encode()).hexdigest()))
        session.commit()
        response.set_cookie(COOKIE, token, max_age=31536000, httponly=True,
                            secure=self.context.secure_cookie, samesite="lax", path="/api")
        return {"status": "ready"}

    def people(self, session):
        ensure_catalogue_seeded(session, self.context)
        return [PersonOutput(id=p.id, name=p.name)
                for p in session.scalars(select(Person).order_by(Person.name))]

    def person_portrait(self, person_id: str):
        return FileResponse(portrait_path(self.context, person_id), media_type="image/jpeg")

    def submit_guess(self, puzzle_date: date, body, request: Request, session):
        if puzzle_date != self.context.current_date():
            raise ApiError(409, ErrorCode.NOT_TODAYS_PUZZLE, "Guesses are accepted only for today's UTC puzzle")
        existing_player = player(session, request, lock=True)
        puzzle = self._puzzle_for(session, puzzle_date)
        person = resolve_person(session, body.guess)
        game = session.scalar(select(Game).where(
            Game.player_id == existing_player.token_hash, Game.puzzle_date == puzzle_date
        ))
        if game is None:
            game = Game(player_id=existing_player.token_hash, puzzle_date=puzzle_date,
                        guesses_used=0, status="playing")
            session.add(game)
            session.flush()
        previous = session.scalar(select(Guess).where(
            Guess.game_id == game.id, Guess.request_id == str(body.request_id)
        ))
        if previous:
            if previous.person_id != person.id:
                raise ApiError(409, ErrorCode.REQUEST_ID_REUSED, "Request ID was already used for a different guess")
            return self._game_output(session, puzzle, game)
        if game.status != "playing":
            raise ApiError(409, ErrorCode.GAME_FINISHED, "This puzzle is already finished")
        if session.scalar(select(Guess.id).where(
                Guess.game_id == game.id, Guess.person_id == person.id)) is not None:
            raise ApiError(409, ErrorCode.ALREADY_GUESSED, "This person has already been guessed")
        game.guesses_used += 1
        session.add(Guess(game_id=game.id, request_id=str(body.request_id),
                          person_id=person.id, number=game.guesses_used))
        maximum = len(puzzle.levels)
        game.status = finish_status(game.guesses_used, maximum, person.id == puzzle.target_id)
        if game.status != "playing":
            score = (maximum - game.guesses_used + 1) * 100 if game.status == "won" else 0
            session.add(Score(game_id=game.id, score=score))
        session.flush()
        output = self._game_output(session, puzzle, game)
        session.commit()
        return output

    def skip_guess(self, puzzle_date: date, body, request: Request, session):
        if puzzle_date != self.context.current_date():
            raise ApiError(409, ErrorCode.NOT_TODAYS_PUZZLE, "Guesses are accepted only for today's UTC puzzle")
        existing_player = player(session, request, lock=True)
        puzzle = self._puzzle_for(session, puzzle_date)
        game = session.scalar(select(Game).where(
            Game.player_id == existing_player.token_hash, Game.puzzle_date == puzzle_date
        ))
        if game is None:
            game = Game(player_id=existing_player.token_hash, puzzle_date=puzzle_date,
                        guesses_used=0, status="playing")
            session.add(game)
            session.flush()
        previous = session.scalar(select(Guess).where(
            Guess.game_id == game.id, Guess.request_id == str(body.request_id)
        ))
        if previous:
            if previous.person_id is not None:
                raise ApiError(409, ErrorCode.REQUEST_ID_REUSED, "Request ID was already used for a guess")
            return self._game_output(session, puzzle, game)
        if game.status != "playing":
            raise ApiError(409, ErrorCode.GAME_FINISHED, "This puzzle is already finished")
        game.guesses_used += 1
        session.add(Guess(game_id=game.id, request_id=str(body.request_id),
                          person_id=None, number=game.guesses_used))
        game.status = finish_status(game.guesses_used, len(puzzle.levels), False)
        if game.status == "lost":
            session.add(Score(game_id=game.id, score=0))
        session.flush()
        output = self._game_output(session, puzzle, game)
        session.commit()
        return output

    def daily_record(self, request: Request, session):
        existing_player = player(session, request)
        played, total_score = session.execute(
            select(func.count(Score.game_id), func.coalesce(func.sum(Score.score), 0))
            .join(Game, Game.id == Score.game_id).where(Game.player_id == existing_player.token_hash)
        ).one()
        won = session.scalar(select(func.count(Game.id)).where(
            Game.player_id == existing_player.token_hash, Game.status == "won"
        ))
        statuses = dict(session.execute(
            select(Game.puzzle_date, Game.status).where(Game.player_id == existing_player.token_hash)
        ).all())
        return DailyRecordOutput(
            played=played, won=won, total_score=total_score,
            win_streak=win_streak(statuses, self.context.current_date())
        )
