from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta
import json
from pathlib import Path
import shutil
import tempfile
from threading import Barrier
import unittest

from sqlalchemy import delete
from sqlalchemy.orm import Session

from backend.app.catalogue import ROOT, configure_puzzle, normalize_name
from backend.app.context import load_context
from backend.app.database import DailyPuzzle, Game, Guess, Person, Score
from backend.tests.support import ApiTestCase, DAY, PEOPLE_COUNT, PUZZLE_ID


class CatalogueTests(ApiTestCase):
    def test_people_endpoint_backfills_catalogue_before_daily_load(self):
        with Session(self.engine) as session, session.begin():
            session.execute(delete(DailyPuzzle))
            session.execute(delete(Person))
        people = self.client.get("/api/people")
        self.assertEqual(people.status_code, 200, people.text)
        names = {entry["name"] for entry in people.json()}
        self.assertEqual(len(names), PEOPLE_COUNT)
        self.assertIn("Hillary Clinton", names)

    def test_person_added_after_todays_puzzle_can_be_guessed_once_suggested(self):
        with Session(self.engine) as session, session.begin():
            session.execute(delete(Person).where(Person.id == "adele"))
        self.assertIn("Adele", [person["name"] for person in self.client.get("/api/people").json()])
        response = self.guess("Adele")
        self.assertEqual(response.status_code, 200, response.text)

    def test_concurrent_requests_can_seed_the_same_people_on_postgresql(self):
        if self.engine.dialect.name != "postgresql":
            self.skipTest("Requires PIXLE_TEST_DATABASE_URL for PostgreSQL race verification")
        with Session(self.engine) as session, session.begin():
            session.execute(delete(DailyPuzzle))
            session.execute(delete(Person))
        start = Barrier(2)

        def fetch(path):
            start.wait()
            return self.client.get(path)
        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(fetch, ["/api/people", "/api/puzzles/daily"]))
        self.assertEqual([response.status_code for response in responses], [200, 200])
        self.assertEqual(len(responses[0].json()), PEOPLE_COUNT)

    def test_nicknames_resolve_after_import_and_after_runtime_seeding(self):
        self.assertEqual(self.guess("The Rock").json()["guesses"][-1]["name"], "Dwayne Johnson")
        with Session(self.engine) as session, session.begin():
            for table in (Guess, Score, Game, DailyPuzzle, Person):
                session.execute(delete(table))
        self.assertEqual(len(self.client.get("/api/people").json()), PEOPLE_COUNT)
        self.assertEqual(self.guess("the king").json()["guesses"][-1]["name"], "Elvis Presley")

    def test_catalogue_import_idempotency_and_conflict(self):
        configure_puzzle(self.engine, DAY, PUZZLE_ID)
        with Session(self.engine) as session, session.begin():
            session.get(DailyPuzzle, DAY).puzzle_id = "0" * 24
        with self.assertRaisesRegex(ValueError, "already assigned"):
            configure_puzzle(self.engine, DAY, PUZZLE_ID)
        with self.assertRaisesRegex(ValueError, "24 lowercase"):
            configure_puzzle(self.engine, DAY, "../private")

    def test_import_rejects_tampered_puzzle(self):
        copy = self.root / "puzzles"
        shutil.copytree(ROOT / "puzzles", copy)
        path = copy / "public" / PUZZLE_ID / "level-01.jpg"
        path.write_bytes(b"tampered")
        with self.assertRaisesRegex(ValueError, "hash mismatch"):
            configure_puzzle(self.engine, DAY + timedelta(days=1), PUZZLE_ID, puzzle_root=copy)


class StartupVerificationTests(unittest.TestCase):
    def root_with_one_target(self, target_id="albert-einstein"):
        root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, root)
        (root / "people").mkdir()
        shutil.copy(ROOT / "people" / "metadata.json", root / "people" / "metadata.json")
        (root / "puzzles" / "private").mkdir(parents=True)
        shutil.copy(ROOT / "puzzles" / "private" / f"{PUZZLE_ID}.json", root / "puzzles" / "private")
        shutil.copytree(ROOT / "puzzles" / "public" / PUZZLE_ID, root / "puzzles" / "public" / PUZZLE_ID)
        (root / "puzzles" / "private" / "targets.json").write_text(
            json.dumps({"schema_version": 1, "targets": {target_id: PUZZLE_ID}}), encoding="utf-8")
        return root

    def test_startup_loads_the_verified_levels_of_each_target(self):
        context = load_context(self.root_with_one_target(), lambda: DAY, False)
        manifest = json.loads((ROOT / "puzzles" / "public" / PUZZLE_ID / "manifest.json").read_text(encoding="utf-8"))
        self.assertEqual(context.levels, {PUZZLE_ID: manifest["levels"]})

    def test_startup_refuses_a_changed_puzzle_file(self):
        root = self.root_with_one_target()
        (root / "puzzles" / "public" / PUZZLE_ID / "level-01.jpg").write_bytes(b"not the generated image")
        with self.assertRaisesRegex(ValueError, "hash mismatch"):
            load_context(root, lambda: DAY, False)

    def test_startup_refuses_a_target_map_that_points_at_another_person(self):
        with self.assertRaisesRegex(ValueError, "does not show adele"):
            load_context(self.root_with_one_target("adele"), lambda: DAY, False)


class NormalizationTests(unittest.TestCase):
    def test_accents_punctuation_spacing_and_case(self):
        self.assertEqual(normalize_name(" Beyoncé "), normalize_name("BEYONCE"))
        self.assertEqual(normalize_name("J. K. Rowling"), normalize_name("jk-rowling"))
        self.assertNotEqual(normalize_name("Albert Einstein"), normalize_name("Albert E"))
