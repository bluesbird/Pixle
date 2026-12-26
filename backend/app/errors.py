from enum import StrEnum

from fastapi import HTTPException


class ErrorCode(StrEnum):
    """Stable error codes. Clients choose their messages by code, not by status or text."""

    SESSION_REQUIRED = "session_required"
    INVALID_REQUEST = "invalid_request"
    UNKNOWN_PERSON = "unknown_person"
    PUZZLE_NOT_FOUND = "puzzle_not_found"
    NOT_TODAYS_PUZZLE = "not_todays_puzzle"
    PRACTICE_NOT_FOUND = "practice_not_found"
    PRACTICE_UNAVAILABLE = "practice_unavailable"
    IMAGE_NOT_FOUND = "image_not_found"
    GAME_FINISHED = "game_finished"
    ALREADY_GUESSED = "already_guessed"
    REQUEST_ID_REUSED = "request_id_reused"
    DATABASE_UNAVAILABLE = "database_unavailable"
    SIGN_IN_FAILED = "sign_in_failed"
    SIGN_IN_UNAVAILABLE = "sign_in_unavailable"
    SIGN_IN_REQUIRED = "sign_in_required"
    USERNAME_INVALID = "username_invalid"
    USERNAME_NOT_ALLOWED = "username_not_allowed"
    USERNAME_TAKEN = "username_taken"
    APP_OUTDATED = "app_outdated"


class ApiError(HTTPException):
    """An HTTP error that also carries an ErrorCode; returned as {"detail": ..., "code": ...}."""

    def __init__(self, status_code: int, code: ErrorCode, detail: str):
        super().__init__(status_code, detail)
        self.code = code
