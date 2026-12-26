import base64
from datetime import date
import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from urllib.parse import parse_qs, urlencode, urlsplit
from uuid import uuid4

from fastapi.testclient import TestClient
from sqlalchemy import text

from backend.app.catalogue import ROOT, configure_puzzle
from backend.app.database import Base, make_engine
from backend.app.errors import ApiError, ErrorCode
from backend.app.main import create_app
from backend.app.players.player_sessions import COOKIE


DAY = date(2026, 10, 28)
TARGETS = json.loads((ROOT / "puzzles" / "private" / "targets.json").read_text(encoding="utf-8"))["targets"]
PUZZLE_ID = TARGETS["albert-einstein"]
PEOPLE_COUNT = len(json.loads((ROOT / "people" / "metadata.json").read_text(encoding="utf-8"))["people"])


class FakeGoogle:
    """Stands in for Google. A code is "<subject>:<state>". As at Google, it works once, and only with the
    PKCE verifier whose S256 challenge came with that state. An ID token is "<subject>:<nonce>"."""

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

    def verified_id_token_subject(self, token, nonce):
        subject, _, token_nonce = token.partition(":")
        if not subject or token_nonce != nonce:
            raise ApiError(400, ErrorCode.SIGN_IN_FAILED, "The ID token has another nonce")
        return subject


class ApiTestCase(unittest.TestCase):
    """A fresh database and API with one player session, and the helpers that several test files share."""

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

    def play_daily(self, puzzle_date, names, client=None):
        configure_puzzle(self.engine, puzzle_date, PUZZLE_ID)
        self.today = puzzle_date
        for name in names:
            self.assertEqual(self.guess(name, client=client, puzzle_date=puzzle_date).status_code, 200)

    def assertError(self, response, status, code):
        self.assertEqual((response.status_code, response.json().get("code")), (status, code), response.text)
        self.assertIn("detail", response.json())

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

    def id_token(self, subject, client=None):
        """The ID token Google issues to the app for its current session cookie."""
        token = (client or self.client).cookies.get(COOKIE)
        return f"{subject}:{hashlib.sha256(token.encode()).hexdigest()}"

    def sign_in_with_id_token(self, id_token, client=None):
        return (client or self.client).post("/api/sign-in/google/token", json={"id_token": id_token})

    def assertRedirect(self, response, location):
        self.assertEqual((response.status_code, response.headers.get("location")), (303, location), response.text)

    def change_username(self, username, client=None):
        return (client or self.client).post("/api/me/username", json={"username": username})

    def username(self, client=None):
        return (client or self.client).post("/api/session").json()["username"]

    def leaderboard(self, client=None):
        response = (client or self.client).get("/api/leaderboard")
        self.assertEqual(response.status_code, 200, response.text)
        return response.json()
