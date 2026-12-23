import base64
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta
import hashlib
import json
import os
from pathlib import Path
import shutil
import tempfile
import unittest
from unittest.mock import patch
from urllib.parse import parse_qs, urlencode, urlsplit
from uuid import uuid4

from alembic import command
from alembic.autogenerate import compare_metadata
from alembic.runtime.migration import MigrationContext
from fastapi.testclient import TestClient
from sqlalchemy import delete, func, select, text
from sqlalchemy.dialects import postgresql
from sqlalchemy.orm import Session
from sqlalchemy.schema import CreateTable

from backend.app import create_app
from backend.browser_sessions import COOKIE
from backend.catalogue import ROOT, configure_puzzle, normalize_name, person_aliases, verified_levels
from backend.context import load_context
from backend.database import Base, BrowserSession, DailyPuzzle, Game, Guess, LinkedIdentity, Person, Player, Score, make_engine
from backend.errors import ApiError, ErrorCode
from backend.manage import alembic_config, migrate, rename_player
from backend.sign_in import STATE_COOKIE, google_sign_in_from_environment


DAY = date(2026, 10, 28)
TARGETS = json.loads((ROOT / "puzzles" / "private" / "targets.json").read_text(encoding="utf-8"))["targets"]
PUZZLE_ID = TARGETS["albert-einstein"]
SECOND_PUZZLE_ID = next(puzzle_id for person_id, puzzle_id in TARGETS.items() if person_id != "albert-einstein")
PEOPLE_COUNT = len(json.loads((ROOT / "people" / "metadata.json").read_text(encoding="utf-8"))["people"])
NO_GOOGLE = {"GOOGLE_CLIENT_ID": "", "GOOGLE_CLIENT_SECRET": "", "PUBLIC_URL": ""}


class FakeGoogle:
    """Stands in for Google. A code is "<subject>:<state>". As at Google, it works once, and only with the
    PKCE verifier whose S256 challenge came with that state."""

    def __init__(self):
        self.challenges = {}

    def authorization_url(self, state, code_challenge):
        self.challenges[state] = code_challenge
        return "https://accounts.google.test/auth?" + urlencode({"state": state})

    def verified_subject(self, code, code_verifier):
        subject, _, state = code.partition(":")
        challenge = base64.urlsafe_b64encode(hashlib.sha256(code_verifier.encode()).digest()).rstrip(b"=").decode()
        if not subject or self.challenges.pop(state, None) != challenge:
            raise ApiError(400, ErrorCode.SIGN_IN_FAILED, "Google refused the code")
        return subject


class ApiTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        test_url = os.environ.get("PIXLE_TEST_DATABASE_URL")
        if test_url:
            base_engine = make_engine(test_url)
            self.schema = "pixle_test_" + uuid4().hex
            with base_engine.begin() as connection:
                connection.execute(text(f'CREATE SCHEMA "{self.schema}"'))
            self.engine = base_engine.execution_options(schema_translate_map={None: self.schema})

            def cleanup():
                with base_engine.begin() as connection:
                    connection.execute(text(f'DROP SCHEMA "{self.schema}" CASCADE'))
                base_engine.dispose()
            self.addCleanup(cleanup)
        else:
            self.engine = make_engine("sqlite:///" + str(self.root / "api.db"))
            self.addCleanup(self.engine.dispose)
        Base.metadata.create_all(self.engine)
        configure_puzzle(self.engine, DAY, PUZZLE_ID)
        self.today = DAY
        self.app = create_app(self.engine, today=lambda: self.today, secure_cookie=False, google=FakeGoogle())
        self.client = TestClient(self.app)
        self.client.__enter__()
        self.addCleanup(self.client.__exit__, None, None, None)
        self.assertEqual(self.client.post("/api/session").status_code, 201)

    def guess(self, name, request_id=None, client=None, puzzle_date=DAY):
        return (client or self.client).post(
            f"/api/puzzles/{puzzle_date}/guesses",
            json={"guess": name, "request_id": request_id or str(uuid4())},
        )

    def practice_guess(self, practice_id, name, request_id=None, client=None):
        return (client or self.client).post(
            f"/api/practice/{practice_id}/guesses",
            json={"guess": name, "request_id": request_id or str(uuid4())},
        )

    def skip(self, request_id=None, client=None):
        return (client or self.client).post(
            f"/api/puzzles/{DAY}/skip",
            json={"request_id": request_id or str(uuid4())},
        )

    def practice_skip(self, practice_id, request_id=None, client=None):
        return (client or self.client).post(
            f"/api/practice/{practice_id}/skip",
            json={"request_id": request_id or str(uuid4())},
        )

    def available_puzzle_ids(self):
        private_root = ROOT / "puzzles" / "private"
        puzzle_ids = set()
        for metadata_path in private_root.glob("*.json"):
            if metadata_path.name == "targets.json":
                continue
            payload = json.loads(metadata_path.read_text(encoding="utf-8"))
            puzzle_ids.add(payload["puzzle_id"])
        return puzzle_ids

    def test_daily_initial_state_and_suggestions_do_not_identify_target(self):
        response = self.client.get("/api/puzzles/daily")
        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["date"], DAY.isoformat())
        self.assertEqual((body["guesses_used"], body["max_guesses"], body["level"]["level"]), (0, 5, 1))
        self.assertNotIn("target_name", body)
        self.assertNotIn("target_id", body)
        self.assertNotIn("score", body)
        self.assertNotIn("einstein", response.text.lower())
        self.assertEqual(response.headers["cache-control"], "no-store")
        people = self.client.get("/api/people").json()
        self.assertEqual(len(people), PEOPLE_COUNT)
        self.assertTrue(all(set(person) == {"id", "name"} for person in people))
        self.assertTrue(body["credits_url"].endswith("/credits.md"))
        self.assertEqual(self.client.get("/puzzles/private/" + PUZZLE_ID + ".json").status_code, 404)

    def test_wrong_guess_reveals_next_level_and_reload_preserves_progress(self):
        body = self.guess("Taylor Swift").json()
        self.assertEqual(body["status"], "playing")
        self.assertEqual(body["level"]["level"], 2)
        self.assertEqual(body["guesses_used"], 1)
        self.assertFalse(body["guesses"][0]["correct"])
        self.assertNotIn("target_name", body)
        self.assertEqual(self.client.get("/api/puzzles/daily").json(), body)

    def test_correct_guess_and_daily_record(self):
        self.guess("Taylor Swift")
        body = self.guess(" ALBERT--Einstein! ").json()
        self.assertEqual(body["status"], "won")
        self.assertEqual(body["guesses_used"], 2)
        self.assertEqual(body["score"], 400)
        self.assertEqual(body["level"]["level"], 2)
        self.assertEqual(body["target_name"], "Albert Einstein")
        self.assertTrue(body["guesses"][-1]["correct"])
        self.assertEqual(self.client.get("/api/daily-record").json(),
                         {"played": 1, "won": 1, "total_score": 400, "win_streak": 1})
        self.assertEqual(self.guess("Adele").status_code, 409)
        self.assertTrue(body["portrait_url"].startswith("/api/people/"))

    def play_daily(self, puzzle_date, names, client=None):
        configure_puzzle(self.engine, puzzle_date, PUZZLE_ID)
        self.today = puzzle_date
        for name in names:
            self.assertEqual(self.guess(name, client=client, puzzle_date=puzzle_date).status_code, 200)

    def win_streak(self):
        return self.client.get("/api/daily-record").json()["win_streak"]

    def test_win_streak_counts_consecutive_daily_wins(self):
        for offset in range(3):
            self.play_daily(DAY + timedelta(days=offset), ["Albert Einstein"])
        self.assertEqual(self.win_streak(), 3)

    def test_win_streak_ends_at_a_loss(self):
        self.play_daily(DAY, ["Albert Einstein"])
        self.play_daily(DAY + timedelta(days=1), ["Adele", "Beyonce", "Rihanna", "Taylor Swift", "Drake"])
        self.assertEqual(self.win_streak(), 0)
        self.play_daily(DAY + timedelta(days=2), ["Albert Einstein"])
        self.assertEqual(self.win_streak(), 1)

    def test_win_streak_ends_at_a_daily_puzzle_not_played(self):
        self.play_daily(DAY, ["Albert Einstein"])
        self.play_daily(DAY + timedelta(days=2), ["Albert Einstein"])
        self.assertEqual(self.win_streak(), 1)

    def test_unfinished_today_does_not_end_the_win_streak(self):
        self.play_daily(DAY, ["Albert Einstein"])
        self.play_daily(DAY + timedelta(days=1), [])
        self.assertEqual(self.win_streak(), 1)
        self.play_daily(DAY + timedelta(days=1), ["Adele"])
        self.assertEqual(self.win_streak(), 1)
        self.play_daily(DAY + timedelta(days=2), [])
        self.assertEqual(self.win_streak(), 0)

    def test_original_image_is_hidden_until_finish(self):
        initial = self.client.get("/api/puzzles/daily").json()
        self.assertNotIn("portrait_url", initial)
        finished = self.guess("Albert Einstein").json()
        self.assertEqual(self.client.get(finished["portrait_url"]).status_code, 200)

    def test_practice_game_is_unscored_and_separate_from_daily_record(self):
        practice = self.client.post("/api/practice/pixelated").json()
        self.assertEqual(practice["mode"], "practice")
        self.assertEqual(practice["status"], "playing")
        self.assertIn("practice_id", practice)
        self.assertNotIn("score", practice)
        self.assertTrue(all("/api/practice/" + practice["practice_id"] + "/" in level["url"]
                            for level in practice["levels"]))
        self.assertEqual(self.client.get(practice["levels"][0]["url"]).status_code, 200)
        self.assertEqual(self.client.get("/api/practice/" + practice["practice_id"]).status_code, 200)
        self.assertNotIn("portrait_url", practice)
        body = practice
        for person in self.client.get("/api/people").json():
            if body["status"] != "playing":
                break
            response = self.practice_guess(practice["practice_id"], person["name"])
            self.assertEqual(response.status_code, 200)
            body = response.json()
            if body["status"] == "won":
                break
        self.assertIn(body["status"], ("won", "lost"))
        self.assertNotIn("score", body)
        self.assertEqual(self.client.get(body["portrait_url"]).status_code, 200)
        self.assertEqual(self.client.get("/api/daily-record").json(),
                         {"played": 0, "won": 0, "total_score": 0, "win_streak": 0})

    def test_mosaic_practice_uses_available_puzzle_levels(self):
        tomorrow = DAY + timedelta(days=1)
        configure_puzzle(self.engine, tomorrow, SECOND_PUZZLE_ID)
        practice = self.client.post("/api/practice/mosaic").json()
        self.assertEqual(practice["mode"], "practice")
        self.assertEqual(practice["status"], "playing")
        self.assertIn("practice_id", practice)
        puzzle_id = practice["puzzle_id"]
        self.assertIn(puzzle_id, self.available_puzzle_ids())
        self.assertTrue(practice["level"]["url"].startswith("/puzzles/" + puzzle_id + "/level-"))
        self.assertEqual(practice["credits_url"], f"/puzzles/{puzzle_id}/credits.md")

    def test_mosaic_practice_works_without_configured_daily_entries(self):
        with Session(self.engine) as session, session.begin():
            session.execute(delete(DailyPuzzle))
        practice = self.client.post("/api/practice/mosaic").json()
        self.assertEqual(practice["mode"], "practice")
        self.assertEqual(practice["status"], "playing")
        self.assertIn(practice["puzzle_id"], self.available_puzzle_ids())
        self.assertTrue(practice["level"]["url"].startswith("/puzzles/" + practice["puzzle_id"] + "/level-"))

    def test_mosaic_practice_needs_a_catalogue(self):
        with Session(self.engine) as session, session.begin():
            session.execute(delete(DailyPuzzle))
            session.execute(delete(Person))
        self.assertError(self.client.post("/api/practice/mosaic"), 404, "practice_unavailable")

    def test_mosaic_practice_never_shows_todays_daily_puzzle(self):
        second_target = next(person_id for person_id, puzzle_id in TARGETS.items() if puzzle_id == SECOND_PUZZLE_ID)
        with Session(self.engine) as session, session.begin():
            session.execute(delete(Person).where(Person.id.not_in(["albert-einstein", second_target])))
        puzzle_ids = {self.client.post("/api/practice/mosaic").json()["puzzle_id"] for _ in range(20)}
        self.assertEqual(puzzle_ids, {SECOND_PUZZLE_ID})

    def test_mosaic_practice_is_unavailable_when_only_todays_target_remains(self):
        with Session(self.engine) as session, session.begin():
            session.execute(delete(Person).where(Person.id != "albert-einstein"))
        self.assertError(self.client.post("/api/practice/mosaic"), 404, "practice_unavailable")

    def test_practice_game_expires_a_day_after_its_last_guess(self):
        now = [1000.0]
        day = 24 * 60 * 60
        with patch("backend.practice.monotonic", lambda: now[0]):
            practice_id = self.client.post("/api/practice/mosaic").json()["practice_id"]
            now[0] += day - 1
            skipped = self.client.post(f"/api/practice/{practice_id}/skip", json={"request_id": str(uuid4())})
            self.assertEqual(skipped.json()["guesses_used"], 1)
            now[0] += day - 1
            self.assertEqual(self.client.get(f"/api/practice/{practice_id}").json()["guesses_used"], 1)
            now[0] += 1
            self.assertError(self.client.get(f"/api/practice/{practice_id}"), 404, "practice_not_found")

    def test_each_player_keeps_their_twenty_most_recent_practice_games(self):
        with TestClient(self.app) as other:
            self.assertEqual(other.post("/api/session").status_code, 201)
            others_round = other.post("/api/practice/mosaic").json()["practice_id"]
            games = [self.client.post("/api/practice/mosaic").json()["practice_id"] for _ in range(21)]
            self.assertError(self.client.get(f"/api/practice/{games[0]}"), 404, "practice_not_found")
            for practice_id in games[1:]:
                self.assertEqual(self.client.get(f"/api/practice/{practice_id}").status_code, 200)
            self.assertEqual(other.get(f"/api/practice/{others_round}").status_code, 200)

    def test_skip_advances_level_without_name_guess(self):
        body = self.skip().json()
        self.assertEqual(body["status"], "playing")
        self.assertEqual(body["guesses_used"], 1)
        self.assertEqual(body["level"]["level"], 2)
        self.assertEqual(body["guesses"][-1], {"number": 1, "skipped": True, "correct": False})
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["guesses"][-1],
                         {"number": 1, "skipped": True, "correct": False})
        replay_id = str(uuid4())
        first = self.skip(replay_id).json()
        second = self.skip(replay_id).json()
        self.assertEqual(first, second)

    def test_skip_leaves_every_person_guessable(self):
        self.skip()
        first = next(person["name"] for person in self.client.get("/api/people").json()
                     if person["id"] != "albert-einstein")
        response = self.guess(first)
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual([(guess["skipped"], guess.get("name")) for guess in response.json()["guesses"]],
                         [(True, None), (False, first)])

    def test_request_id_cannot_be_reused_between_guess_and_skip(self):
        guessed = str(uuid4())
        self.guess("Adele", guessed)
        self.assertError(self.skip(guessed), 409, "request_id_reused")
        skipped = str(uuid4())
        self.skip(skipped)
        self.assertError(self.guess("Beyonce", skipped), 409, "request_id_reused")
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["guesses_used"], 2)

    def test_five_skips_lose_the_daily_game(self):
        for _ in range(5):
            body = self.skip().json()
        self.assertEqual((body["status"], body["score"], body["guesses_used"]), ("lost", 0, 5))
        self.assertEqual([guess["skipped"] for guess in body["guesses"]], [True] * 5)
        self.assertEqual(body["target_name"], "Albert Einstein")
        self.assertEqual(self.client.get("/api/daily-record").json(),
                         {"played": 1, "won": 0, "total_score": 0, "win_streak": 0})

    def test_practice_skip_advances_without_scoring(self):
        practice = self.client.post("/api/practice/pixelated").json()
        body = self.practice_skip(practice["practice_id"]).json()
        self.assertEqual(body["status"], "playing")
        self.assertEqual(body["guesses_used"], 1)
        self.assertEqual(body["guesses"][-1], {"number": 1, "skipped": True, "correct": False})
        for _ in range(4):
            body = self.practice_skip(practice["practice_id"]).json()
        self.assertEqual(body["status"], "lost")
        self.assertNotIn("score", body)

    def test_practice_replays_return_the_recorded_guess(self):
        practice_id = self.client.post("/api/practice/pixelated").json()["practice_id"]
        skip_id, guess_id = str(uuid4()), str(uuid4())
        skipped = self.practice_skip(practice_id, skip_id).json()
        self.assertEqual(self.practice_skip(practice_id, skip_id).json(), skipped)
        self.assertError(self.practice_guess(practice_id, "Adele", skip_id), 409, "request_id_reused")
        guessed = self.practice_guess(practice_id, "Adele", guess_id).json()
        self.assertEqual(guessed["guesses_used"], 2)
        self.assertEqual(self.practice_guess(practice_id, "Adele", guess_id).json(), guessed)
        self.assertError(self.practice_guess(practice_id, "Beyonce", guess_id), 409, "request_id_reused")
        self.assertError(self.practice_skip(practice_id, guess_id), 409, "request_id_reused")
        self.assertError(self.practice_guess(practice_id, "Adele"), 409, "already_guessed")
        self.assertEqual(self.client.get(f"/api/practice/{practice_id}").json()["guesses_used"], 2)

    def test_practice_skip_works_with_only_the_target_in_the_catalogue(self):
        target = "albert-einstein"
        with Session(self.engine) as session, session.begin():
            session.execute(delete(DailyPuzzle))
            session.execute(delete(Person).where(Person.id != target))
        practice = self.client.post("/api/practice/mosaic").json()
        response = self.practice_skip(practice["practice_id"])
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(response.json()["guesses_used"], 1)

    def test_first_and_last_guess_scoring(self):
        self.assertEqual(self.guess("albert-einstein").json()["score"], 500)
        with TestClient(self.app) as other:
            other.post("/api/session")
            for name in ["Adele", "Beyonce", "Rihanna", "Taylor Swift"]:
                self.assertEqual(self.guess(name, client=other).status_code, 200)
            body = self.guess("Albert Einstein", client=other).json()
            self.assertEqual((body["status"], body["score"], body["guesses_used"]), ("won", 100, 5))

    def test_loss_persists_one_zero_score_result(self):
        for name in ["Adele", "Beyonce", "Rihanna", "Taylor Swift", "Drake"]:
            response = self.guess(name)
            self.assertEqual(response.status_code, 200, response.text)
        body = response.json()
        self.assertEqual((body["status"], body["score"], body["level"]["level"]), ("lost", 0, 5))
        self.assertEqual(body["target_name"], "Albert Einstein")
        self.assertEqual(self.guess("Albert Einstein").status_code, 409)
        self.assertEqual(self.client.get("/api/daily-record").json(),
                         {"played": 1, "won": 0, "total_score": 0, "win_streak": 0})

    def test_idempotent_submission_and_conflicting_replay(self):
        request_id = str(uuid4())
        original = self.guess("Albert Einstein", request_id)
        self.assertEqual(self.guess("Albert Einstein", request_id).json(), original.json())
        self.assertEqual(self.guess("Adele", request_id).status_code, 409)
        with Session(self.engine) as session:
            self.assertEqual(session.scalar(select(func.count(Score.game_id))), 1)
            self.assertEqual(session.scalar(select(func.count(Guess.id))), 1)

    def test_duplicate_person_does_not_use_a_guess(self):
        self.guess("Beyonce")
        self.assertEqual(self.guess("BEYONCE").status_code, 409)
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["guesses_used"], 1)

    def assertError(self, response, status, code):
        self.assertEqual((response.status_code, response.json().get("code")), (status, code), response.text)
        self.assertIn("detail", response.json())

    def test_errors_carry_machine_readable_codes(self):
        with TestClient(self.app) as anonymous:
            self.assertError(anonymous.get("/api/puzzles/daily"), 401, "session_required")
        self.assertError(self.client.post(f"/api/puzzles/{DAY}/guesses", json={"guess": 42}), 422, "invalid_request")
        self.assertError(self.guess("not-a-person"), 422, "unknown_person")
        self.assertError(self.client.get("/api/practice/" + "0" * 32), 404, "practice_not_found")
        self.assertError(self.client.get(f"/api/puzzles/{DAY + timedelta(days=1)}"), 404, "puzzle_not_found")
        self.assertError(self.client.get("/api/people/nobody/portrait"), 404, "image_not_found")
        request_id = str(uuid4())
        self.guess("Adele", request_id)
        self.assertError(self.guess("Beyonce", request_id), 409, "request_id_reused")
        self.assertError(self.guess("Adele"), 409, "already_guessed")
        self.guess("Albert Einstein")
        self.assertError(self.guess("Beyonce"), 409, "game_finished")
        self.today = DAY + timedelta(days=1)
        self.assertError(self.client.post(f"/api/puzzles/{DAY}/skip", json={"request_id": str(uuid4())}),
                         409, "not_todays_puzzle")

    def test_invalid_inputs_cannot_submit_score_or_use_a_guess(self):
        cases = [
            {"guess": "", "request_id": str(uuid4())},
            {"guess": "!!!", "request_id": str(uuid4())},
            {"guess": "x" * 201, "request_id": str(uuid4())},
            {"guess": "Adele", "request_id": "invalid"},
            {"guess": "Adele", "request_id": str(uuid4()), "score": 500},
            {"guess": "Adele", "request_id": str(uuid4()), "correct": True},
            {"guess": 42, "request_id": str(uuid4())},
            {"guess": "not-a-person", "request_id": str(uuid4())},
        ]
        for body in cases:
            with self.subTest(body=body):
                response = self.client.post(f"/api/puzzles/{DAY}/guesses", json=body)
                self.assertEqual(response.status_code, 422, response.text)
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["guesses_used"], 0)
        self.assertEqual(self.client.get("/api/daily-record").json()["played"], 0)
        self.assertEqual(self.client.get("/api/puzzles/not-a-date").status_code, 422)

    def test_date_selection_no_future_leak_and_expired_submissions(self):
        tomorrow = DAY + timedelta(days=1)
        configure_puzzle(self.engine, tomorrow, PUZZLE_ID)
        self.assertEqual(self.client.get(f"/api/puzzles/{tomorrow}").status_code, 404)
        self.assertEqual(self.client.get(f"/api/puzzles/{DAY - timedelta(days=1)}").status_code, 404)
        self.today = tomorrow
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["date"], tomorrow.isoformat())
        self.assertEqual(self.guess("Adele").status_code, 409)
        self.assertEqual(self.client.get(f"/api/puzzles/{DAY}").status_code, 200)

    def test_missing_daily_puzzle(self):
        self.today = DAY + timedelta(days=2)
        first = self.client.get("/api/puzzles/daily")
        self.assertEqual(first.status_code, 200, first.text)
        self.assertEqual(first.json()["date"], self.today.isoformat())
        second = self.client.get("/api/puzzles/daily")
        self.assertEqual(second.status_code, 200, second.text)
        self.assertEqual(first.json()["puzzle_id"], second.json()["puzzle_id"])

    def test_auto_daily_assignment_populates_people_on_fresh_db(self):
        with Session(self.engine) as session, session.begin():
            session.execute(delete(DailyPuzzle))
            session.execute(delete(Person))
        self.today = DAY + timedelta(days=3)
        response = self.client.get("/api/puzzles/daily")
        self.assertEqual(response.status_code, 200, response.text)
        body = response.json()
        self.assertEqual(body["date"], self.today.isoformat())
        with Session(self.engine) as session:
            self.assertGreater(session.scalar(select(func.count(Person.id))), 0)
            self.assertIsNotNone(session.get(DailyPuzzle, self.today))

    def test_people_endpoint_backfills_catalogue_before_daily_load(self):
        with Session(self.engine) as session, session.begin():
            session.execute(delete(DailyPuzzle))
            session.execute(delete(Person))
        people = self.client.get("/api/people")
        self.assertEqual(people.status_code, 200, people.text)
        names = {entry["name"] for entry in people.json()}
        self.assertEqual(len(names), PEOPLE_COUNT)
        self.assertIn("Hillary Clinton", names)

    def test_nicknames_resolve_after_import_and_after_runtime_seeding(self):
        self.assertEqual(self.guess("The Rock").json()["guesses"][-1]["name"], "Dwayne Johnson")
        with Session(self.engine) as session, session.begin():
            for table in (Guess, Score, Game, DailyPuzzle, Person):
                session.execute(delete(table))
        self.assertEqual(len(self.client.get("/api/people").json()), PEOPLE_COUNT)
        self.assertEqual(self.guess("the king").json()["guesses"][-1]["name"], "Elvis Presley")

    def test_player_isolation_cookie_and_hashed_storage(self):
        self.guess("Adele")
        with TestClient(self.app) as other:
            self.assertEqual(other.get("/api/puzzles/daily").status_code, 401)
            self.assertEqual(other.get("/api/daily-record").status_code, 401)
            self.assertEqual(self.guess("Adele", client=other).status_code, 401)
            response = other.post("/api/session")
            self.assertIn("HttpOnly", response.headers["set-cookie"])
            self.assertIn("SameSite=lax", response.headers["set-cookie"])
            self.assertNotIn("token", response.text)
            self.assertEqual(other.get("/api/puzzles/daily").json()["guesses_used"], 0)
        token = self.client.cookies.get(COOKIE)
        self.assertEqual(self.client.post("/api/session").status_code, 201)
        self.assertEqual(self.client.cookies.get(COOKIE), token)
        with Session(self.engine) as session:
            self.assertIsNotNone(session.get(BrowserSession, hashlib.sha256(token.encode()).hexdigest()))
            self.assertIsNone(session.get(BrowserSession, token))

    def test_secure_cookie_default(self):
        app = create_app(self.engine, today=lambda: DAY, secure_cookie=True)
        with TestClient(app, base_url="https://testserver") as client:
            response = client.post("/api/session")
            self.assertIn("Secure", response.headers["set-cookie"])
            self.assertEqual(client.get("/api/puzzles/daily").status_code, 200)

    def start_sign_in(self, client=None):
        """Starts a sign-in and returns the state the browser takes to Google."""
        response = (client or self.client).get("/api/sign-in/google", follow_redirects=False)
        self.assertEqual(response.status_code, 303, response.text)
        return parse_qs(urlsplit(response.headers["location"]).query)["state"][0]

    def sign_in(self, subject, client=None):
        """Signs in as the Google account `subject` and returns the callback's response."""
        client = client or self.client
        state = self.start_sign_in(client)
        return client.get("/api/sign-in/google/callback", params={"code": f"{subject}:{state}", "state": state},
                          follow_redirects=False)

    def assertRedirect(self, response, location):
        self.assertEqual((response.status_code, response.headers.get("location")), (303, location), response.text)

    def test_first_sign_in_keeps_the_anonymous_games_and_leaves_a_new_anonymous_player(self):
        anonymous = {"status": "ready", "signed_in": False, "username": None}
        self.assertEqual(self.client.post("/api/session").json(), anonymous)
        self.guess("Albert Einstein")
        self.assertRedirect(self.sign_in("alice"), "/?signed_in=new")
        session = self.client.post("/api/session").json()
        self.assertTrue(session["signed_in"])
        self.assertRegex(session["username"], r"^[a-z]+ [a-z]+$")
        self.assertEqual(self.client.get("/api/daily-record").json()["won"], 1)
        self.assertEqual(self.client.post("/api/sign-out").status_code, 204)
        self.assertEqual(self.client.post("/api/session").json(), anonymous)
        self.assertEqual(self.client.get("/api/daily-record").json()["played"], 0)
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["guesses_used"], 0)
        self.assertRedirect(self.sign_in("alice"), "/")
        self.assertEqual(self.client.post("/api/session").json()["username"], session["username"])
        self.assertEqual(self.client.get("/api/daily-record").json()["won"], 1)

    def test_a_second_browser_switches_to_the_signed_in_player_and_back_to_its_anonymous_player(self):
        self.sign_in("alice")
        self.guess("Albert Einstein")
        username = self.client.post("/api/session").json()["username"]
        with TestClient(self.app) as other:
            other.post("/api/session")
            self.guess("Adele", client=other)
            self.assertRedirect(self.sign_in("alice", other), "/")
            self.assertEqual(other.post("/api/session").json(),
                             {"status": "ready", "signed_in": True, "username": username})
            self.assertEqual(other.get("/api/puzzles/daily").json()["status"], "won")
            self.assertEqual(other.post("/api/sign-out").status_code, 204)
            self.assertFalse(other.post("/api/session").json()["signed_in"])
            self.assertEqual([guess["name"] for guess in other.get("/api/puzzles/daily").json()["guesses"]], ["Adele"])
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["status"], "won")

    def test_sign_in_moves_todays_game_only_to_a_signed_in_player_without_one(self):
        def guessed_names(client):
            return [guess["name"] for guess in client.get("/api/puzzles/daily").json()["guesses"]]

        self.sign_in("alice")
        self.client.post("/api/sign-out")
        with TestClient(self.app) as first, TestClient(self.app) as second:
            for client, name in ((first, "Adele"), (second, "Rihanna")):
                client.post("/api/session")
                self.guess(name, client=client)
                self.sign_in("alice", client)
                self.assertEqual(guessed_names(client), ["Adele"])
                client.post("/api/sign-out")
            self.assertEqual(guessed_names(first), [])
            self.assertEqual(guessed_names(second), ["Rihanna"])

    def test_sign_in_without_a_valid_browser_session_creates_one_first(self):
        for token in (None, "short", "u" * 43):
            with self.subTest(token=token), TestClient(self.app) as client:
                if token:
                    client.cookies.set(COOKIE, token, path="/api")
                self.assertRedirect(self.sign_in(f"alice-{token}", client), "/?signed_in=new")
                self.assertTrue(client.post("/api/session").json()["signed_in"])

    def test_sign_in_state_lives_in_a_short_lived_cookie_of_the_sign_in_routes(self):
        cookie = self.client.get("/api/sign-in/google", follow_redirects=False).headers["set-cookie"]
        for attribute in (STATE_COOKIE + "=", "HttpOnly", "Max-Age=600", "Path=/api/sign-in", "SameSite=lax"):
            self.assertIn(attribute, cookie)
        self.sign_in("alice")
        self.assertIsNone(self.client.cookies.get(STATE_COOKIE))

    def test_failed_and_cancelled_sign_ins_redirect_and_leave_the_player_anonymous(self):
        failed = "/?sign_in_error=sign_in_failed"
        cases = {
            "cancelled": (lambda state: {"error": "access_denied", "state": state}, "/"),
            "forged state": (lambda state: {"code": "alice:" + state, "state": "forged"}, failed),
            "no state": (lambda state: {"code": "alice:" + state}, failed),
            "verification failed": (lambda state: {"code": "alice:unknown", "state": state}, failed),
        }
        for case, (params, location) in cases.items():
            with self.subTest(case):
                state = self.start_sign_in()
                response = self.client.get("/api/sign-in/google/callback", params=params(state), follow_redirects=False)
                self.assertRedirect(response, location)
                self.assertFalse(self.client.post("/api/session").json()["signed_in"])

    def test_sign_in_rotates_the_token(self):
        old_token = self.client.cookies.get(COOKIE)
        self.guess("Adele")
        self.sign_in("alice")
        self.assertNotIn(self.client.cookies.get(COOKIE), (None, old_token))
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["guesses_used"], 1)
        with TestClient(self.app) as stale:
            stale.cookies.set(COOKIE, old_token, path="/api")
            self.assertError(stale.get("/api/puzzles/daily"), 401, "session_required")

    def test_sign_out_keeps_the_token_and_needs_a_browser_session(self):
        self.sign_in("alice")
        token = self.client.cookies.get(COOKIE)
        response = self.client.post("/api/sign-out")
        self.assertEqual((response.status_code, response.headers.get("set-cookie")), (204, None))
        self.assertEqual(self.client.cookies.get(COOKIE), token)
        with TestClient(self.app) as anonymous:
            self.assertError(anonymous.post("/api/sign-out"), 401, "session_required")

    def test_deleting_an_account_removes_the_player_and_every_browser_falls_back_to_its_anonymous_player(self):
        self.sign_in("alice")
        self.change_username("Quiet Comet")
        self.play_daily(DAY, ["Adele", "Albert Einstein"])
        self.play_daily(DAY + timedelta(days=1), ["Albert Einstein"])
        with TestClient(self.app) as other:
            other.post("/api/session")
            self.guess("Rihanna", client=other, puzzle_date=self.today)
            self.sign_in("alice", other)
            self.assertEqual(self.leaderboard(other)["own_rank"], 1)

            response = self.client.post("/api/me/delete")
            self.assertEqual((response.status_code, response.headers.get("set-cookie")), (204, None))
            for client, guessed in ((self.client, []), (other, ["Rihanna"])):
                self.assertEqual(client.post("/api/session").json(),
                                 {"status": "ready", "signed_in": False, "username": None})
                self.assertEqual([guess["name"] for guess in client.get("/api/puzzles/daily").json()["guesses"]],
                                 guessed)
            self.assertEqual(self.leaderboard(other), {"rows": [], "own_rank": None})
            self.assertError(other.post("/api/me/delete"), 403, "sign_in_required")
        with Session(self.engine) as session:
            # Only the second browser's anonymous game with its one guess is left.
            self.assertEqual([session.scalar(select(func.count()).select_from(model))
                              for model in (Game, Guess, Score, LinkedIdentity)], [1, 1, 0, 0])
            self.assertIsNone(session.scalar(select(Player).where(Player.username_key == "quiet comet")))

        self.assertRedirect(self.sign_in("alice"), "/?signed_in=new")
        self.assertEqual(self.client.get("/api/daily-record").json()["played"], 0)
        self.assertEqual(self.change_username("quiet comet").status_code, 200)

    def test_only_a_signed_in_player_can_delete_an_account(self):
        self.guess("Adele")
        self.assertError(self.client.post("/api/me/delete"), 403, "sign_in_required")
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["guesses_used"], 1)
        with TestClient(self.app) as no_session:
            self.assertError(no_session.post("/api/me/delete"), 401, "session_required")

    def test_usernames_are_unique_ignoring_case(self):
        with Session(self.engine) as session, session.begin():
            session.add(Player(username="Sleepy Otter", username_key="sleepy otter"))
        usernames = []
        with patch("backend.usernames.ADJECTIVES", ("sleepy",)), patch("backend.usernames.NOUNS", ("otter",)):
            for subject in ("alice", "bob"):
                with TestClient(self.app) as client:
                    self.assertRedirect(self.sign_in(subject, client), "/?signed_in=new")
                    usernames.append(client.post("/api/session").json()["username"])
        for username in usernames:
            self.assertRegex(username, r"^sleepy otter \d+$")
        self.assertNotEqual(usernames[0], usernames[1])

    def test_sign_in_is_unavailable_without_google_configuration(self):
        with patch.dict(os.environ, NO_GOOGLE):
            app = create_app(self.engine, today=lambda: DAY, secure_cookie=False)
        with TestClient(app) as client:
            client.post("/api/session")
            for path in ("/api/sign-in/google", "/api/sign-in/google/callback?code=x&state=y"):
                self.assertRedirect(client.get(path, follow_redirects=False), "/?sign_in_error=sign_in_unavailable")

    def test_partial_google_configuration_refuses_to_start(self):
        with patch.dict(os.environ, {**NO_GOOGLE, "GOOGLE_CLIENT_ID": "client-id"}):
            with self.assertRaisesRegex(ValueError, "GOOGLE_CLIENT_SECRET"):
                create_app(self.engine, today=lambda: DAY, secure_cookie=False)

    def test_google_sign_in_asks_for_the_openid_scope_with_pkce(self):
        configuration = {"GOOGLE_CLIENT_ID": "client-id", "GOOGLE_CLIENT_SECRET": "secret",
                         "PUBLIC_URL": "https://pixle.example/"}
        with patch.dict(os.environ, configuration):
            url = urlsplit(google_sign_in_from_environment().authorization_url("the-state", "the-challenge"))
        self.assertEqual(url.netloc, "accounts.google.com")
        self.assertEqual(parse_qs(url.query), {
            "client_id": ["client-id"], "redirect_uri": ["https://pixle.example/api/sign-in/google/callback"],
            "response_type": ["code"], "scope": ["openid"], "state": ["the-state"],
            "code_challenge": ["the-challenge"], "code_challenge_method": ["S256"],
        })

    def change_username(self, username, client=None):
        return (client or self.client).post("/api/me/username", json={"username": username})

    def username(self, client=None):
        return (client or self.client).post("/api/session").json()["username"]

    def test_a_signed_in_player_changes_their_username_with_spaces_trimmed_and_collapsed(self):
        self.sign_in("alice")
        response = self.change_username("  Quiet   Comet 7 ")
        self.assertEqual((response.status_code, response.json()),
                         (200, {"status": "ready", "signed_in": True, "username": "Quiet Comet 7"}))
        self.assertEqual(self.username(), "Quiet Comet 7")
        for valid in ("abc", " " + "W" * 20 + " ", "a  b"):
            with self.subTest(valid=valid):
                self.assertEqual(self.change_username(valid).status_code, 200)
                self.assertEqual(self.username(), " ".join(valid.split()))

    def test_invalid_usernames_are_refused_and_change_nothing(self):
        self.sign_in("alice")
        username = self.username()
        for invalid in ("ab", "W" * 21, "Quiet-Comet", "Quiet_Comet", "Zoë Comet", "Ｑuiet Comet", "", "   "):
            with self.subTest(invalid=invalid):
                self.assertError(self.change_username(invalid), 422, "username_invalid")
        self.assertError(self.client.post("/api/me/username", json={"username": 42}), 422, "invalid_request")
        self.assertEqual(self.username(), username)

    def test_blocklisted_usernames_are_refused_but_innocent_words_that_contain_them_pass(self):
        self.sign_in("alice")
        for blocked in ("Supershit", "Fu ck", "Ass Hat", "Sex 99", "Admin", "Admin2", "PixleTeam"):
            with self.subTest(blocked=blocked):
                self.assertError(self.change_username(blocked), 422, "username_not_allowed")
        for innocent in ("Grape Classic", "Passionate Bass", "Peacock Sussex", "Badminton Titan", "Analyst"):
            with self.subTest(innocent=innocent):
                self.assertEqual(self.change_username(innocent).status_code, 200)
                self.assertEqual(self.username(), innocent)

    def test_a_username_another_player_has_is_taken_ignoring_case(self):
        self.sign_in("alice")
        self.change_username("Quiet Comet")
        with TestClient(self.app) as other:
            other.post("/api/session")
            self.sign_in("bob", other)
            username = self.username(other)
            self.assertError(self.change_username("QUIET comet", other), 409, "username_taken")
            self.assertEqual(self.username(other), username)
        self.assertEqual(self.username(), "Quiet Comet")

    def test_a_player_can_change_the_case_of_their_own_username(self):
        self.sign_in("alice")
        username = self.username().upper()
        self.assertEqual(self.change_username(username).json()["username"], username)
        self.assertEqual(self.username(), username)

    def test_only_a_signed_in_player_can_change_a_username(self):
        self.assertError(self.change_username("Quiet Comet"), 403, "sign_in_required")
        self.sign_in("alice")
        self.client.post("/api/sign-out")
        self.assertError(self.change_username("Quiet Comet"), 403, "sign_in_required")
        self.assertIsNone(self.username())
        with TestClient(self.app) as no_session:
            self.assertError(self.change_username("Quiet Comet", no_session), 401, "session_required")

    def test_an_admin_renames_a_player_found_by_their_username_ignoring_case(self):
        self.sign_in("alice")
        self.change_username("Quiet Comet")
        self.assertEqual(rename_player(self.engine, "quiet COMET", "  Calm   Heron "),
                         'Renamed "Quiet Comet" to "Calm Heron".')
        self.assertEqual(self.username(), "Calm Heron")

    def test_renaming_a_player_needs_a_known_username_and_a_valid_new_one(self):
        self.sign_in("alice")
        self.change_username("Quiet Comet")
        with self.assertRaisesRegex(ValueError, "No player has the username"):
            rename_player(self.engine, "Calm Heron", "Brave Finch")
        with self.assertRaises(ApiError) as refused:
            rename_player(self.engine, "Quiet Comet", "Admin")
        self.assertEqual(refused.exception.code, ErrorCode.USERNAME_NOT_ALLOWED)
        self.assertEqual(self.username(), "Quiet Comet")

    def signed_in_browser(self, subject, username):
        """A new browser signed in as the Google account `subject`, renamed to `username`."""
        client = TestClient(self.app)
        client.__enter__()
        self.addCleanup(client.__exit__, None, None, None)
        self.sign_in(subject, client)
        self.assertEqual(self.change_username(username, client).status_code, 200)
        return client

    def leaderboard(self, client=None):
        response = (client or self.client).get("/api/leaderboard")
        self.assertEqual(response.status_code, 200, response.text)
        return response.json()

    def test_leaderboard_ranks_signed_in_players_by_total_score_then_average_then_username(self):
        lose = ["Adele", "Beyonce", "Rihanna", "Taylor Swift", "Drake"]
        heron = self.signed_in_browser("heron", "Calm Heron")
        finch = self.signed_in_browser("finch", "Brave Finch")
        amber = self.signed_in_browser("amber", "amber comet")
        otter = self.signed_in_browser("otter", "Lucky Otter")
        self.play_daily(DAY, ["Albert Einstein"])  # The anonymous player's 500 points never count.
        self.play_daily(DAY, ["Albert Einstein"], heron)
        self.play_daily(DAY, ["Albert Einstein"], finch)
        self.play_daily(DAY + timedelta(days=1), ["Albert Einstein"], heron)
        self.play_daily(DAY + timedelta(days=1), lose, finch)
        self.play_daily(DAY + timedelta(days=2), ["Albert Einstein"], finch)
        for client in (amber, otter):
            self.play_daily(DAY + timedelta(days=2), ["Adele", "Albert Einstein"], client)
        practice_id = heron.post("/api/practice/pixelated").json()["practice_id"]
        for _ in range(5):
            self.practice_skip(practice_id, client=heron)

        rows = [
            # 1000 points from 2 games (500 on average) beat 1000 points from 3 games (333 on average).
            {"rank": 1, "username": "Calm Heron", "played": 2, "won": 2, "total_score": 1000, "win_streak": 2},
            {"rank": 2, "username": "Brave Finch", "played": 3, "won": 2, "total_score": 1000, "win_streak": 1},
            # Equal totals and averages: the username decides, ignoring case.
            {"rank": 3, "username": "amber comet", "played": 1, "won": 1, "total_score": 400, "win_streak": 1},
            {"rank": 4, "username": "Lucky Otter", "played": 1, "won": 1, "total_score": 400, "win_streak": 1},
        ]
        self.assertEqual(self.leaderboard(), {"rows": rows, "own_rank": None})
        self.assertEqual(self.leaderboard(finch), {"rows": rows, "own_rank": 2})

    def test_leaderboard_adds_the_own_row_below_the_top_fifty(self):
        with Session(self.engine) as session, session.begin():
            for number in range(1, 61):
                player = Player(username=f"Player {number:02}", username_key=f"player {number:02}")
                session.add(player)
                session.flush()
                game = Game(player_id=player.id, puzzle_date=DAY, guesses_used=1, status="won")
                session.add_all([LinkedIdentity(provider="google", subject=f"player-{number}", player_id=player.id), game])
                session.flush()
                session.add(Score(game_id=game.id, score=500))
        self.sign_in("alice")
        for _ in range(5):
            self.skip()

        board = self.leaderboard()
        self.assertEqual([row["rank"] for row in board["rows"]], list(range(1, 51)) + [61])
        self.assertEqual((board["rows"][49]["username"], board["rows"][50]["username"]), ("Player 50", self.username()))
        self.assertEqual(board["own_rank"], 61)
        with TestClient(self.app) as anonymous:
            anonymous.post("/api/session")
            self.assertEqual(len(self.leaderboard(anonymous)["rows"]), 50)

    def test_a_signed_in_player_without_a_finished_daily_game_is_not_ranked(self):
        self.play_daily(DAY, ["Albert Einstein"], self.signed_in_browser("finch", "Brave Finch"))
        self.sign_in("alice")
        self.guess("Adele")
        self.assertEqual(self.leaderboard(), {"rows": [
            {"rank": 1, "username": "Brave Finch", "played": 1, "won": 1, "total_score": 500, "win_streak": 1},
        ], "own_rank": None})

    def test_the_leaderboard_needs_a_browser_session(self):
        with TestClient(self.app) as no_session:
            self.assertError(no_session.get("/api/leaderboard"), 401, "session_required")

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

    def test_postgresql_schema_compiles(self):
        for table in Base.metadata.sorted_tables:
            sql = str(CreateTable(table).compile(dialect=postgresql.dialect()))
            self.assertIn("CREATE TABLE", sql)

    def test_concurrent_first_guesses_are_serialized_on_postgresql(self):
        if self.engine.dialect.name != "postgresql":
            self.skipTest("Requires PIXLE_TEST_DATABASE_URL for PostgreSQL row-lock verification")
        token = self.client.cookies.get(COOKIE)

        def submit(name):
            with TestClient(self.app) as client:
                client.cookies.set(COOKIE, token, path="/api")
                return self.guess(name, client=client)
        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(submit, ["Adele", "Rihanna"]))
        self.assertEqual([response.status_code for response in responses], [200, 200])
        self.assertEqual(self.client.get("/api/puzzles/daily").json()["guesses_used"], 2)
        with Session(self.engine) as session:
            self.assertEqual(session.scalar(select(func.count(Game.id))), 1)

    def test_concurrent_terminal_retries_create_one_result_on_postgresql(self):
        if self.engine.dialect.name != "postgresql":
            self.skipTest("Requires PIXLE_TEST_DATABASE_URL for PostgreSQL row-lock verification")
        token = self.client.cookies.get(COOKIE)
        request_id = str(uuid4())

        def submit(_):
            with TestClient(self.app) as client:
                client.cookies.set(COOKIE, token, path="/api")
                return self.guess("Albert Einstein", request_id, client)
        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(submit, range(2)))
        self.assertEqual([response.status_code for response in responses], [200, 200])
        self.assertEqual(responses[0].json(), responses[1].json())
        with Session(self.engine) as session:
            self.assertEqual(session.scalar(select(func.count(Guess.id))), 1)
            self.assertEqual(session.scalar(select(func.count(Score.game_id))), 1)

    def test_concurrent_auto_daily_assignment_is_idempotent_on_postgresql(self):
        if self.engine.dialect.name != "postgresql":
            self.skipTest("Requires PIXLE_TEST_DATABASE_URL for PostgreSQL race verification")
        target_day = DAY + timedelta(days=10)
        with Session(self.engine) as session, session.begin():
            session.execute(delete(DailyPuzzle).where(DailyPuzzle.date == target_day))
        self.today = target_day

        def fetch_daily():
            with TestClient(self.app) as client:
                client.post("/api/session")
                return client.get("/api/puzzles/daily")

        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(lambda _: fetch_daily(), range(2)))
        self.assertEqual([response.status_code for response in responses], [200, 200])
        first = responses[0].json()
        second = responses[1].json()
        self.assertEqual(first["date"], target_day.isoformat())
        self.assertEqual(first["puzzle_id"], second["puzzle_id"])
        with Session(self.engine) as session:
            self.assertEqual(
                session.scalar(select(func.count(DailyPuzzle.date)).where(DailyPuzzle.date == target_day)),
                1,
            )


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


class NormalizationTests(unittest.TestCase):
    def test_accents_punctuation_spacing_and_case(self):
        self.assertEqual(normalize_name(" Beyoncé "), normalize_name("BEYONCE"))
        self.assertEqual(normalize_name("J. K. Rowling"), normalize_name("jk-rowling"))
        self.assertNotEqual(normalize_name("Albert Einstein"), normalize_name("Albert E"))


if __name__ == "__main__":
    unittest.main()
