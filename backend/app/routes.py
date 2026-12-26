from datetime import date

from fastapi import Depends, Request, Response
from sqlalchemy import text

from backend.app.players.player_sessions import create_session
from backend.app.players.usernames import change_username
from backend.app.schemas import (
    GameOutput, GuessInput, IdTokenInput, PersonOutput, SessionOutput, SignInOutput, SkipInput, DailyRecordOutput,
    LeaderboardOutput, UsernameInput,
)


def register_routes(app, session_dependency, daily_service, practice_service, sign_in_service, leaderboard_service):
    @app.get("/api/health")
    def health(session=Depends(session_dependency)):
        session.execute(text("SELECT 1"))
        return {"status": "ok"}

    @app.post("/api/session", status_code=201, response_model=SessionOutput)
    def start_session(request: Request, response: Response, session=Depends(session_dependency)):
        return create_session(daily_service.context, request, response, session)

    @app.get("/api/sign-in/google")
    def start_sign_in(request: Request, session=Depends(session_dependency)):
        return sign_in_service.start(request, session)

    @app.get("/api/sign-in/google/callback")
    def finish_sign_in(request: Request, code: str | None = None, state: str | None = None,
                       error: str | None = None, session=Depends(session_dependency)):
        return sign_in_service.callback(request, session, code, state, error)

    @app.post("/api/sign-in/google/token", response_model=SignInOutput)
    def sign_in_with_id_token(body: IdTokenInput, request: Request, response: Response,
                              session=Depends(session_dependency)):
        return sign_in_service.sign_in_with_id_token(request, response, session, body.id_token)

    @app.post("/api/sign-out", status_code=204)
    def sign_out(request: Request, session=Depends(session_dependency)):
        sign_in_service.sign_out(request, session)

    @app.post("/api/me/username", response_model=SessionOutput)
    def set_username(body: UsernameInput, request: Request, session=Depends(session_dependency)):
        return change_username(session, request, body.username)

    @app.post("/api/me/delete", status_code=204)
    def delete_account(request: Request, session=Depends(session_dependency)):
        sign_in_service.delete_account(request, session)

    @app.get("/api/people", response_model=list[PersonOutput])
    def people(session=Depends(session_dependency)):
        return daily_service.people(session)

    @app.get("/api/people/{person_id}/portrait")
    def person_portrait(person_id: str):
        return daily_service.person_portrait(person_id)

    @app.get("/api/puzzles/daily", response_model=GameOutput, response_model_exclude_none=True)
    def daily(request: Request, session=Depends(session_dependency)):
        return daily_service.retrieve(daily_service.context.current_date(), request, session)

    @app.get("/api/puzzles/{puzzle_date}", response_model=GameOutput, response_model_exclude_none=True)
    def puzzle(puzzle_date: date, request: Request, session=Depends(session_dependency)):
        return daily_service.retrieve(puzzle_date, request, session)

    @app.post("/api/puzzles/{puzzle_date}/guesses", response_model=GameOutput,
              response_model_exclude_none=True)
    def submit_guess(puzzle_date: date, body: GuessInput, request: Request, session=Depends(session_dependency)):
        return daily_service.submit_guess(puzzle_date, body, request, session)

    @app.post("/api/puzzles/{puzzle_date}/skip", response_model=GameOutput,
              response_model_exclude_none=True)
    def skip_guess(puzzle_date: date, body: SkipInput, request: Request, session=Depends(session_dependency)):
        return daily_service.skip_guess(puzzle_date, body, request, session)

    @app.post("/api/practice/pixelated", response_model=GameOutput, response_model_exclude_none=True)
    def start_practice_pixelated(request: Request, session=Depends(session_dependency)):
        return practice_service.start_practice_pixelated(request, session)

    @app.post("/api/practice/mosaic", response_model=GameOutput, response_model_exclude_none=True)
    def start_practice_mosaic(request: Request, session=Depends(session_dependency)):
        return practice_service.start_practice_mosaic(request, session)

    @app.get("/api/practice/{practice_id}", response_model=GameOutput, response_model_exclude_none=True)
    def get_practice(practice_id: str, request: Request, session=Depends(session_dependency)):
        return practice_service.get_practice(practice_id, request, session)

    @app.post("/api/practice/{practice_id}/guesses", response_model=GameOutput, response_model_exclude_none=True)
    def submit_practice_guess(practice_id: str, body: GuessInput, request: Request, session=Depends(session_dependency)):
        return practice_service.submit_practice_guess(practice_id, body, request, session)

    @app.post("/api/practice/{practice_id}/skip", response_model=GameOutput, response_model_exclude_none=True)
    def skip_practice_guess(practice_id: str, body: SkipInput, request: Request, session=Depends(session_dependency)):
        return practice_service.skip_practice_guess(practice_id, body, request, session)

    @app.get("/api/practice/{practice_id}/level-{level}.jpg")
    def practice_level(practice_id: str, level: int, request: Request, session=Depends(session_dependency)):
        return practice_service.practice_level(practice_id, level, request, session)

    @app.get("/api/daily-record", response_model=DailyRecordOutput)
    def daily_record(request: Request, session=Depends(session_dependency)):
        return daily_service.daily_record(request, session)

    @app.get("/api/leaderboard", response_model=LeaderboardOutput)
    def leaderboard(request: Request, session=Depends(session_dependency)):
        return leaderboard_service.leaderboard(request, session)
