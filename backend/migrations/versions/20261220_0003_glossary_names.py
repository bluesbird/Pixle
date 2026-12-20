"""rename tables and columns to the glossary terms

Revision ID: 20261220_0003
Revises: 20261213_0002
Create Date: 2026-12-20 18:00:00

Only renames: every row, key, index and CHECK constraint is kept. Both PostgreSQL and SQLite
rename in place, and both rewrite the CHECK constraints that mention a renamed column.
"""

from typing import Sequence, Union

from alembic import op


# revision identifiers, used by Alembic.
revision: str = "20261220_0003"
down_revision: Union[str, Sequence[str], None] = "20261213_0002"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.rename_table("puzzles", "daily_puzzles")
    op.alter_column("daily_puzzles", "asset_id", new_column_name="puzzle_id")
    op.alter_column("games", "attempts", new_column_name="guesses_used")
    op.alter_column("guesses", "attempt", new_column_name="number")
    op.rename_table("results", "scores")
    op.alter_column("scores", "completed_at", new_column_name="finished_at")


def downgrade() -> None:
    op.alter_column("scores", "finished_at", new_column_name="completed_at")
    op.rename_table("scores", "results")
    op.alter_column("guesses", "number", new_column_name="attempt")
    op.alter_column("games", "guesses_used", new_column_name="attempts")
    op.alter_column("daily_puzzles", "puzzle_id", new_column_name="asset_id")
    op.rename_table("daily_puzzles", "puzzles")
