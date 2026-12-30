from datetime import date
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, field_validator

from backend.app.catalogue import normalize_name


class GuessInput(BaseModel):
    model_config = ConfigDict(extra="forbid")

    guess: str = Field(min_length=1, max_length=200)
    request_id: UUID

    @field_validator("guess")
    @classmethod
    def meaningful_guess(cls, value):
        if not normalize_name(value):
            raise ValueError("Guess must contain a person's name")
        return value


class SkipInput(BaseModel):
    model_config = ConfigDict(extra="forbid")
    request_id: UUID


class IdTokenInput(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id_token: str


class UsernameInput(BaseModel):
    model_config = ConfigDict(extra="forbid")
    username: str  # No limits here: clean_username decides, so the player learns what a username may be.


class PersonOutput(BaseModel):
    id: str
    name: str


class LevelOutput(BaseModel):
    level: int
    grid: int
    width: int
    height: int
    url: str


class GuessOutput(BaseModel):
    number: int
    skipped: bool
    name: str | None = None  # The guessed person's name; absent for a skip.
    correct: bool


class GameOutput(BaseModel):
    date: date
    puzzle_id: str
    mode: str
    status: str
    guesses_used: int
    max_guesses: int
    level: LevelOutput
    levels: list[LevelOutput]
    guesses: list[GuessOutput]
    credits_url: str
    practice_id: str | None = None
    pixelated_levels: list[LevelOutput] | None = None  # A practice game's levels as pixelations of the portrait.
    portrait_url: str | None = None
    score: int | None = None
    target_name: str | None = None


class SessionOutput(BaseModel):
    status: str
    signed_in: bool
    username: str | None  # The signed-in player's username; None while not signed in.


class SignInOutput(SessionOutput):
    first_sign_in: bool  # Whether the linked identity is new, so the username was just chosen at random.


class DailyRecordOutput(BaseModel):
    played: int
    won: int
    total_score: int
    win_streak: int


class LeaderboardRow(DailyRecordOutput):
    rank: int
    username: str


class LeaderboardOutput(BaseModel):
    rows: list[LeaderboardRow]  # The top 50 by rank, then the current player's row if it ranks below them.
    own_rank: int | None  # The current signed-in player's rank; None when anonymous or without a finished daily game.
