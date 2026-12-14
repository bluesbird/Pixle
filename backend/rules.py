"""Turn rules shared by the daily puzzle and practice rounds."""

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


def visible_level(levels, attempts, status):
    index = attempts if status == "playing" else max(0, attempts - 1)
    return levels[min(index, len(levels) - 1)]


def finish_status(attempts, max_attempts, correct):
    if correct:
        return "won"
    return "lost" if attempts >= max_attempts else "playing"
