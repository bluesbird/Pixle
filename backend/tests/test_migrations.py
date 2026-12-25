import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from uuid import uuid4

from alembic import command
from alembic.autogenerate import compare_metadata
from alembic.runtime.migration import MigrationContext
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.dialects import postgresql
from sqlalchemy.schema import CreateTable

from backend.app.catalogue import ROOT, person_aliases, verified_levels
from backend.app.database import Base, make_engine
from backend.app.main import create_app
from backend.app.manage import alembic_config, migrate
from backend.app.players.browser_sessions import COOKIE
from backend.tests.support import DAY, PUZZLE_ID


class MigrationTests(unittest.TestCase):
    def test_migrations_create_the_schema_the_models_describe(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        engine = make_engine(os.environ.get("PIXLE_TEST_DATABASE_URL")
                             or "sqlite:///" + str(Path(temporary.name) / "migrated.db"))
        self.addCleanup(engine.dispose)
        with engine.connect() as connection:
            if engine.dialect.name == "postgresql":
                schema = "pixle_migrations_" + uuid4().hex
                connection.execute(text(f'CREATE SCHEMA "{schema}"'))
                connection.execute(text(f'SET LOCAL search_path TO "{schema}"'))
            config = alembic_config(engine)
            config.attributes["connection"] = connection
            command.upgrade(config, "head")
            context = MigrationContext.configure(connection, opts={"compare_type": True})
            differences = compare_metadata(context, Base.metadata)
            connection.rollback()
        self.assertEqual(differences, [])

    def test_postgresql_schema_compiles(self):
        for table in Base.metadata.sorted_tables:
            sql = str(CreateTable(table).compile(dialect=postgresql.dialect()))
            self.assertIn("CREATE TABLE", sql)


class LegacySchemaTests(unittest.TestCase):
    token = "t" * 43

    def legacy_database(self, revision, games):
        """A database at an old revision holding one daily game per player, written as SQL because the
        models describe the newest schema. `games` maps each player's cookie token to its game:
        (status, guesses as (person ID, request ID), score)."""
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        engine = make_engine("sqlite:///" + str(Path(temporary.name) / "legacy.db"))
        self.addCleanup(engine.dispose)
        config = alembic_config(engine)
        records = json.loads((ROOT / "people" / "metadata.json").read_text(encoding="utf-8"))["people"]
        _, levels = verified_levels(ROOT / "puzzles", PUZZLE_ID)
        with engine.begin() as connection:
            config.attributes["connection"] = connection
            command.upgrade(config, revision)
            connection.execute(text("INSERT INTO people (id, name, aliases) VALUES (:id, :name, :aliases)"), [
                {"id": record["id"], "name": record["name"], "aliases": json.dumps(person_aliases(record))}
                for record in records
            ])
            connection.execute(text(
                "INSERT INTO puzzles (date, asset_id, target_id, levels) VALUES (:date, :asset_id, :target, :levels)"
            ), {"date": DAY.isoformat(), "asset_id": PUZZLE_ID, "target": "albert-einstein", "levels": json.dumps(levels)})
            for token, (status, guesses, score) in games.items():
                player_id = hashlib.sha256(token.encode()).hexdigest()
                connection.execute(text("INSERT INTO players (token_hash, created_at) VALUES (:id, CURRENT_TIMESTAMP)"),
                                   {"id": player_id})
                game_id = connection.execute(text(
                    "INSERT INTO games (player_id, puzzle_date, attempts, status) VALUES (:player, :date, :attempts, :status)"
                ), {"player": player_id, "date": DAY.isoformat(), "attempts": len(guesses), "status": status}).lastrowid
                connection.execute(text(
                    "INSERT INTO guesses (game_id, request_id, person_id, attempt) VALUES (:game, :request, :person, :attempt)"
                ), [{"game": game_id, "request": request_id, "person": person_id, "attempt": number}
                    for number, (person_id, request_id) in enumerate(guesses, start=1)])
                if score is not None:
                    connection.execute(text(
                        "INSERT INTO results (game_id, score, completed_at) VALUES (:game, :score, CURRENT_TIMESTAMP)"
                    ), {"game": game_id, "score": score})
        migrate(engine)
        return engine

    def test_legacy_skips_become_skips_without_a_person(self):
        legacy_skip_id = "s" + str(uuid4())[1:]
        engine = self.legacy_database("20261031_0001", {self.token: (
            "playing", [("adele", str(uuid4())), ("beyonce", legacy_skip_id)], None
        )})

        with TestClient(create_app(engine, today=lambda: DAY, secure_cookie=False)) as client:
            client.cookies.set(COOKIE, self.token, path="/api")
            body = client.get("/api/puzzles/daily").json()
            self.assertEqual([(guess["skipped"], guess.get("name")) for guess in body["guesses"]],
                             [(False, "Adele"), (True, None)])
            response = client.post(f"/api/puzzles/{DAY}/guesses",
                                   json={"guess": "Beyonce", "request_id": str(uuid4())})
            self.assertEqual(response.status_code, 200, response.text)
            self.assertEqual(response.json()["guesses_used"], 3)

    def test_renamed_schema_keeps_finished_games_and_scores(self):
        engine = self.legacy_database("20261213_0002", {self.token: ("won", [("albert-einstein", str(uuid4()))], 500)})

        with TestClient(create_app(engine, today=lambda: DAY, secure_cookie=False)) as client:
            client.cookies.set(COOKIE, self.token, path="/api")
            body = client.get("/api/puzzles/daily").json()
            self.assertEqual((body["status"], body["guesses_used"], body["score"]), ("won", 1, 500))
            self.assertEqual(body["guesses"], [{"number": 1, "skipped": False, "name": "Albert Einstein", "correct": True}])
            self.assertEqual(client.get("/api/daily-record").json(), {"played": 1, "won": 1, "total_score": 500, "win_streak": 1})

    def test_each_cookie_still_reaches_its_players_games_after_browser_sessions(self):
        other_token = "o" * 43
        engine = self.legacy_database("20261213_0002", {
            self.token: ("won", [("albert-einstein", str(uuid4()))], 500),
            other_token: ("playing", [("adele", str(uuid4()))], None),
        })
        app = create_app(engine, today=lambda: DAY, secure_cookie=False)

        with TestClient(app) as client:
            client.cookies.set(COOKIE, self.token, path="/api")
            self.assertEqual(client.post("/api/session").status_code, 201)
            self.assertEqual(client.get("/api/puzzles/daily").json()["status"], "won")
            self.assertEqual(client.get("/api/daily-record").json()["total_score"], 500)
        with TestClient(app) as client:
            client.cookies.set(COOKIE, other_token, path="/api")
            body = client.get("/api/puzzles/daily").json()
            self.assertEqual((body["status"], [guess["name"] for guess in body["guesses"]]), ("playing", ["Adele"]))
            self.assertEqual(client.get("/api/daily-record").json()["played"], 0)
        with TestClient(app) as client:
            self.assertEqual(client.post("/api/session").status_code, 201)
            self.assertEqual(client.get("/api/puzzles/daily").json()["guesses_used"], 0)
            response = client.post(f"/api/puzzles/{DAY}/guesses",
                                   json={"guess": "Albert Einstein", "request_id": str(uuid4())})
            self.assertEqual(response.json()["status"], "won")
            self.assertEqual(client.get("/api/daily-record").json()["played"], 1)
