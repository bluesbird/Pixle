"""add linked identities, usernames and the signed-in player of a browser session

Revision ID: 20261221_0005
Revises: 20261221_0004
Create Date: 2026-12-21 16:30:00
"""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


# revision identifiers, used by Alembic.
revision: str = "20261221_0005"
down_revision: Union[str, Sequence[str], None] = "20261221_0004"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "linked_identities",
        sa.Column("provider", sa.String(length=20), nullable=False),
        sa.Column("subject", sa.String(length=255), nullable=False),
        sa.Column("player_id", sa.Integer(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["player_id"], ["players.id"]),
        sa.PrimaryKeyConstraint("provider", "subject"),
        sa.UniqueConstraint("player_id"),
    )
    op.add_column("players", sa.Column("username", sa.String(length=20), nullable=True))
    op.add_column("players", sa.Column("username_key", sa.String(length=20), nullable=True))
    op.create_index("ix_players_username_key", "players", ["username_key"], unique=True)
    # SQLite adds a foreign key only by recreating the table.
    with op.batch_alter_table("sessions") as batch:
        batch.add_column(sa.Column("signed_in_player_id", sa.Integer(), nullable=True))
        batch.create_foreign_key("sessions_signed_in_player_id_fkey", "players", ["signed_in_player_id"], ["id"])


def downgrade() -> None:
    # Dropping the column drops its foreign key too.
    with op.batch_alter_table("sessions") as batch:
        batch.drop_column("signed_in_player_id")
    op.drop_index("ix_players_username_key", table_name="players")
    with op.batch_alter_table("players") as batch:
        batch.drop_column("username_key")
        batch.drop_column("username")
    op.drop_table("linked_identities")
