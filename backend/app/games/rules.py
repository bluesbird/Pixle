"""Guess rules shared by daily and practice games, and the win streak of daily games."""

from datetime import date, timedelta

from backend.app.schemas import LevelOutput


def level_outputs(puzzle_id, levels):
    prefix = f"/puzzles/{puzzle_id}"
    return [
        LevelOutput(
            level=entry["level"], grid=entry["grid"], width=entry["width"],
            height=entry["height"], url=f"{prefix}/{entry['file']}"
        )
        for entry in levels
    ]


def visible_level(levels, guesses_used, status):
    index = guesses_used if status == "playing" else max(0, guesses_used - 1)
    return levels[min(index, len(levels) - 1)]


def finish_status(guesses_used, max_guesses, correct):
    if correct:
        return "won"
    return "lost" if guesses_used >= max_guesses else "playing"


def win_streak(statuses: dict[date, str], today: date) -> int:
    day = today if statuses.get(today) in ("won", "lost") else today - timedelta(days=1)
    streak = 0
    while statuses.get(day) == "won":
        streak += 1
        day -= timedelta(days=1)
    return streak
