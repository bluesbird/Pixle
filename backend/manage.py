"""Database management and daily puzzle assignment."""

import argparse
from datetime import date
from pathlib import Path

from alembic import command
from alembic.config import Config

from backend.catalogue import configure_puzzle
from backend.database import make_engine


ROOT = Path(__file__).resolve().parents[1]
ALEMBIC_INI = ROOT / "alembic.ini"


def alembic_config(engine=None):
    config = Config(str(ALEMBIC_INI))
    if engine is not None:
        config.set_main_option("sqlalchemy.url", str(engine.url).replace("%", "%%"))
    return config


def migrate(engine):
    config = alembic_config(engine)
    with engine.begin() as connection:
        config.attributes["connection"] = connection
        command.upgrade(config, "head")
    return "Applied pending migrations."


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
        else:
            configure_puzzle(engine, args.date, args.puzzle_id)
            print(f"Configured puzzle for {args.date.isoformat()}.")
    finally:
        engine.dispose()


if __name__ == "__main__":
    main()
