from datetime import timedelta
from io import BytesIO
import json
from unittest.mock import patch
from uuid import uuid4

from fastapi.testclient import TestClient
from PIL import Image
from sqlalchemy import delete
from sqlalchemy.orm import Session

from backend.app.catalogue import ROOT, configure_puzzle
from backend.app.database import DailyPuzzle, Person
from backend.tests.support import ApiTestCase, DAY, TARGETS


SECOND_PUZZLE_ID = next(puzzle_id for person_id, puzzle_id in TARGETS.items() if person_id != "albert-einstein")


class PracticeTests(ApiTestCase):
    def practice_guess(self, practice_id, name, request_id=None, client=None):
        return (client or self.client).post(
            f"/api/practice/{practice_id}/guesses",
            json={"guess": name, "request_id": request_id or str(uuid4())},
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

    def test_mosaic_practice_game_can_also_be_played_pixelated(self):
        practice = self.client.post("/api/practice/mosaic").json()
        practice_id = practice["practice_id"]
        pixelated = practice["pixelated_levels"]
        self.assertEqual([(level["level"], level["grid"]) for level in pixelated],
                         [(level["level"], level["grid"]) for level in practice["levels"]])
        for level in pixelated:
            with Image.open(BytesIO(self.client.get(level["url"]).content)) as image:
                self.assertEqual(image.size, (level["width"], level["height"]))
        self.assertEqual(self.practice_skip(practice_id).json()["pixelated_levels"], pixelated)
        self.assertError(self.client.get(f"/api/practice/{practice_id}/level-06.jpg"), 404, "image_not_found")
        with TestClient(self.app) as other:
            self.assertEqual(other.post("/api/session").status_code, 201)
            self.assertError(other.get(pixelated[0]["url"]), 404, "practice_not_found")

    def test_daily_game_has_no_pixelated_levels(self):
        self.assertNotIn("pixelated_levels", self.client.get("/api/puzzles/daily").json())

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
        with patch("backend.app.games.practice.monotonic", lambda: now[0]):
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
