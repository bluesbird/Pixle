import logging
import os
from contextlib import asynccontextmanager
from datetime import datetime, timezone
from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from prometheus_client import start_http_server
from prometheus_fastapi_instrumentator import Instrumentator
from sqlalchemy import select
from sqlalchemy.exc import SQLAlchemyError

from backend.app.context import load_context, resolve_secure_cookie
from backend.app.database import DailyPuzzle, make_engine, session_dependency_factory
from backend.app.errors import ApiError, ErrorCode
from backend.app.games.daily import DailyService
from backend.app.games.leaderboard import LeaderboardService
from backend.app.games.practice import PracticeService
from backend.app.players.sign_in import SignInService, google_sign_in_from_environment
from backend.app.routes import register_routes


LOGGER = logging.getLogger(__name__)
ROOT = Path(__file__).resolve().parents[2]
# Histogram buckets shared with Mnemo, so both apps' dashboards work alike.
LATENCY_BUCKETS = (0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5, 10, 30)
# The lowest version code of the Android app that the API still answers.
MIN_APP_VERSION = 1


def _is_outdated_app(request: Request):
    try:
        return int(request.headers["X-Pixle-App-Version"]) < MIN_APP_VERSION
    except (KeyError, ValueError):
        # The website sends no version, and an unreadable one counts as none.
        return False


def create_app(engine=None, today=None, secure_cookie=None, google=None):
    owns_engine = engine is None
    database = engine if engine is not None else make_engine()
    current_date = today or (lambda: datetime.now(timezone.utc).date())
    secure_cookie = resolve_secure_cookie(secure_cookie)
    google = google if google is not None else google_sign_in_from_environment()
    # Prometheus metrics are off unless METRICS_PORT is set. They use their own
    # port because the API port is published on the host.
    metrics_port = os.environ.get("METRICS_PORT")

    @asynccontextmanager
    async def lifespan(_):
        metrics_server = start_http_server(int(metrics_port))[0] if metrics_port else None
        try:
            with database.connect() as connection:
                connection.execute(select(DailyPuzzle.date).limit(1))
            yield
        finally:
            if metrics_server is not None:
                metrics_server.shutdown()
            if owns_engine:
                database.dispose()

    app = FastAPI(title="Pixle API", version="0.1.0", lifespan=lifespan)
    context = load_context(ROOT, current_date, secure_cookie)
    session_dependency = session_dependency_factory(database)
    daily_service = DailyService(context)
    practice_service = PracticeService(context)
    sign_in_service = SignInService(context, google)
    leaderboard_service = LeaderboardService(context)

    @app.middleware("http")
    async def private_responses(request, call_next):
        if _is_outdated_app(request):
            # An ApiError raised in a middleware would not reach its handler below.
            response = JSONResponse(status_code=426, content={
                "detail": "This version of the app is too old", "code": ErrorCode.APP_OUTDATED,
            })
        else:
            response = await call_next(request)
        response.headers["Cache-Control"] = "no-store"
        response.headers["X-Content-Type-Options"] = "nosniff"
        return response

    @app.exception_handler(ApiError)
    async def api_error(request: Request, error: ApiError):
        return JSONResponse(status_code=error.status_code, content={"detail": error.detail, "code": error.code})

    @app.exception_handler(RequestValidationError)
    async def validation_error(request: Request, error: RequestValidationError):
        return JSONResponse(status_code=422, content={
            "detail": jsonable_encoder(error.errors()), "code": ErrorCode.INVALID_REQUEST,
        })

    @app.exception_handler(SQLAlchemyError)
    async def database_error(request: Request, error):
        LOGGER.error("Database operation failed for %s", request.url.path, exc_info=error)
        return JSONResponse(status_code=503, content={
            "detail": "Database temporarily unavailable", "code": ErrorCode.DATABASE_UNAVAILABLE,
        })

    register_routes(app, session_dependency, daily_service, practice_service, sign_in_service, leaderboard_service)
    if metrics_port:
        Instrumentator(excluded_handlers=["^/api/health$"]).instrument(
            app, latency_lowr_buckets=LATENCY_BUCKETS
        )
    return app
