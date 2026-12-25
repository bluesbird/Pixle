"""Database management, daily puzzle assignment, and renaming players."""

import argparse
from datetime import date
from pathlib import Path

from alembic import command
from alembic.config import Config
from sqlalchemy import select
from sqlalchemy.orm import Session

from backend.app.catalogue import configure_puzzle
from backend.app.database import Player, make_engine
from backend.app.errors import ApiError
from backend.app.players.usernames import rename


ROOT = Path(__file__).resolve().parents[2]
ALEMBIC_INI = ROOT / "alembic.ini"


def alembic_config(engine=None):
    config = Config(str(ALEMBIC_INI))
    if engine is not None:
        config.set_main_option("sqlalchemy.url", str(engine.url).replace("%", "%%"))
    return config


def migrate(engine):
    config = alembic_config(engine)
    sqlite = engine.dialect.name == "sqlite"
    with engine.connect() as connection:
        if sqlite:
            # SQLite alters a table by copying it and dropping the original, which fails while other
            # tables' foreign keys point at it. foreign_key_check below stands in for enforcement.
            connection.exec_driver_sql("PRAGMA foreign_keys=OFF")
            connection.commit()
        try:
            with connection.begin():
                config.attributes["connection"] = connection
                command.upgrade(config, "head")
                if sqlite and connection.exec_driver_sql("PRAGMA foreign_key_check").first():
                    raise RuntimeError("Migrations left rows whose foreign keys point at nothing")
        finally:
            if sqlite:
                connection.exec_driver_sql("PRAGMA foreign_keys=ON")
                connection.commit()
    return "Applied pending migrations."


def rename_player(engine, old_username, new_username):
    """Gives the signed-in player with the username `old_username`, ignoring case, a new one. Raises ApiError for a
    new username that is invalid or taken."""
    with Session(engine) as session:
        player = session.scalar(select(Player).where(Player.username_key == old_username.lower()))
        if player is None:
            raise ValueError(f'No player has the username "{old_username}"')
        previous = player.username
        username = rename(session, player, new_username)
        session.commit()
    return f'Renamed "{previous}" to "{username}".'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("migrate")
    revision = commands.add_parser("make-migration")
    revision.add_argument("--message", required=True)
    revision.add_argument("--autogenerate", action="store_true")
    configure = commands.add_parser("configure-puzzle")
    configure.add_argument("--date", required=True, type=date.fromisoformat)
    configure.add_argument("--puzzle-id", required=True)
    rename_command = commands.add_parser("rename-player")
    rename_command.add_argument("old_username")
    rename_command.add_argument("new_username")
    args = parser.parse_args()
    engine = make_engine()
    try:
        if args.command == "migrate":
            print(migrate(engine))
        elif args.command == "make-migration":
            config = alembic_config(engine)
            with engine.connect() as connection:
                config.attributes["connection"] = connection
                command.revision(config, message=args.message, autogenerate=args.autogenerate)
            print("Created migration revision.")
        elif args.command == "rename-player":
            try:
                print(rename_player(engine, args.old_username, args.new_username))
            except ApiError as error:
                raise SystemExit(error.detail) from None
            except ValueError as error:
                raise SystemExit(str(error)) from None
        else:
            configure_puzzle(engine, args.date, args.puzzle_id)
            print(f"Configured puzzle for {args.date.isoformat()}.")
    finally:
        engine.dispose()


if __name__ == "__main__":
    main()
