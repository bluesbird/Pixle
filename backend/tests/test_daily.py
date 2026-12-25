from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta
from uuid import uuid4

from fastapi.testclient import TestClient
from sqlalchemy import delete, func, select
from sqlalchemy.orm import Session

from backend.app.catalogue import configure_puzzle
from backend.app.database import DailyPuzzle, Game, Guess, Person, Score
from backend.app.players.browser_sessions import COOKIE
from backend.tests.support import ApiTestCase, DAY, PEOPLE_COUNT, PUZZLE_ID


class DailyTests(ApiTestCase):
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
