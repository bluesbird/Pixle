"""Guess rules shared by daily and practice games."""

from backend.schemas import LevelOutput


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
