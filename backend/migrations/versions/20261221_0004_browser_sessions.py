"""identify players by an integer id and keep cookie tokens in browser sessions

Revision ID: 20261221_0004
Revises: 20261220_0003
Create Date: 2026-12-21 12:00:00

Each player keeps its games and gets one browser session holding its old token hash, so every
cookie still reaches the same games. Written by hand because autogenerate cannot move data.
"""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


# revision identifiers, used by Alembic.
revision: str = "20261221_0004"
down_revision: Union[str, Sequence[str], None] = "20261220_0003"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

# SQLite recreates the table and drops unnamed CHECK constraints unless they are listed.
GAME_CHECKS = (
    sa.CheckConstraint("guesses_used >= 0"),
    sa.CheckConstraint("status IN ('playing', 'won', 'lost')"),
)


def _drop_games_player_id():
    """Drops games.player_id. Its unique constraint and foreign key go with it."""
    with op.batch_alter_table("games", table_args=GAME_CHECKS) as batch:
        batch.drop_index("ix_games_player_id")
        batch.drop_column("player_id")


def _rename_games_new_player_id(column_type, referenced_column):
    """Makes the filled-in games.new_player_id the player_id and rebuilds its constraints."""
    with op.batch_alter_table("games", table_args=GAME_CHECKS) as batch:
        batch.alter_column("new_player_id", new_column_name="player_id",
                           existing_type=column_type, nullable=False)
    # SQLite drops constraints on a column renamed in the same batch, so they get their own.
    with op.batch_alter_table("games", table_args=GAME_CHECKS) as batch:
        batch.create_foreign_key("games_player_id_fkey", "players", ["player_id"], [referenced_column])
        batch.create_unique_constraint("games_player_id_puzzle_date_key", ["player_id", "puzzle_date"])
    op.create_index("ix_games_player_id", "games", ["player_id"])


def upgrade() -> None:
    op.create_table(
        "sessions",
        sa.Column("token_hash", sa.String(length=64), nullable=False),
        sa.Column("anonymous_player_id", sa.Integer(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.PrimaryKeyConstraint("token_hash"),
    )
    op.execute(
        "INSERT INTO sessions (token_hash, anonymous_player_id, created_at) "
        "SELECT token_hash, ROW_NUMBER() OVER (ORDER BY created_at, token_hash), created_at FROM players"
    )
    op.add_column("games", sa.Column("new_player_id", sa.Integer()))
    op.execute(
        "UPDATE games SET new_player_id = "
        "(SELECT anonymous_player_id FROM sessions WHERE sessions.token_hash = games.player_id)"
    )
    _drop_games_player_id()
    op.drop_table("players")
    op.create_table(
        "players",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.PrimaryKeyConstraint("id"),
    )
    op.execute("INSERT INTO players (id, created_at) SELECT anonymous_player_id, created_at FROM sessions")
    if op.get_bind().dialect.name == "postgresql":
        # The rows above bypassed the id sequence, so new players would reuse their ids.
        op.execute("SELECT setval(pg_get_serial_sequence('players', 'id'), "
                   "COALESCE((SELECT MAX(id) FROM players), 0) + 1, false)")
    with op.batch_alter_table("sessions") as batch:
        batch.create_foreign_key("sessions_anonymous_player_id_fkey", "players", ["anonymous_player_id"], ["id"])
    _rename_games_new_player_id(sa.Integer(), "id")


def downgrade() -> None:
    op.add_column("games", sa.Column("new_player_id", sa.String(length=64)))
    op.execute(
        "UPDATE games SET new_player_id = "
        "(SELECT token_hash FROM sessions WHERE sessions.anonymous_player_id = games.player_id)"
    )
    _drop_games_player_id()
    players = op.get_bind().execute(sa.text(
        "SELECT sessions.token_hash, players.created_at FROM sessions "
        "JOIN players ON players.id = sessions.anonymous_player_id"
    )).all()
    op.drop_table("sessions")
    op.drop_table("players")
    legacy_players = op.create_table(
        "players",
        sa.Column("token_hash", sa.String(length=64), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.PrimaryKeyConstraint("token_hash"),
    )
    op.bulk_insert(legacy_players, [{"token_hash": token_hash, "created_at": created_at}
                                    for token_hash, created_at in players])
    _rename_games_new_player_id(sa.String(length=64), "token_hash")
