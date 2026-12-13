"""store skips as guesses without a person

Revision ID: 20261213_0002
Revises: 20261031_0001
Create Date: 2026-12-13 16:40:00

Skips used to borrow an unguessed person and mark the request ID with a leading "s".
"""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


# revision identifiers, used by Alembic.
revision: str = "20261213_0002"
down_revision: Union[str, Sequence[str], None] = "20261031_0001"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

# SQLite recreates the table and drops unnamed CHECK constraints unless they are listed.
GUESS_CHECKS = (sa.CheckConstraint("attempt > 0"),)


def upgrade() -> None:
    with op.batch_alter_table("guesses", table_args=GUESS_CHECKS) as batch:
        batch.alter_column("person_id", existing_type=sa.String(length=100), nullable=True)
    op.execute("UPDATE guesses SET person_id = NULL WHERE request_id LIKE 's%'")


def downgrade() -> None:
    skips = op.get_bind().scalar(sa.text("SELECT COUNT(*) FROM guesses WHERE person_id IS NULL"))
    if skips:
        raise RuntimeError(f"{skips} skips have no person; the old schema cannot store them")
    with op.batch_alter_table("guesses", table_args=GUESS_CHECKS) as batch:
        batch.alter_column("person_id", existing_type=sa.String(length=100), nullable=False)
