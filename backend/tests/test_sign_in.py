from datetime import timedelta
import hashlib
import json
import os
import time
from types import SimpleNamespace
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient
from google.auth import crypt, jwt
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from backend.app.database import Game, Guess, LinkedIdentity, Player, PlayerSession, Score
from backend.app.errors import ApiError
from backend.app.main import create_app
from backend.app.players.player_sessions import COOKIE
from backend.app.players.sign_in import STATE_COOKIE, google_sign_in_from_environment
from backend.tests.support import ApiTestCase, DAY


NO_GOOGLE = {"GOOGLE_CLIENT_ID": "", "GOOGLE_CLIENT_SECRET": "", "PUBLIC_URL": ""}
GOOGLE = {"GOOGLE_CLIENT_ID": "client-id", "GOOGLE_CLIENT_SECRET": "secret", "PUBLIC_URL": "https://pixle.example/"}


class SignInTests(ApiTestCase):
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
            self.assertIsNotNone(session.get(PlayerSession, hashlib.sha256(token.encode()).hexdigest()))
            self.assertIsNone(session.get(PlayerSession, token))

    def test_secure_cookie_default(self):
        app = create_app(self.engine, today=lambda: DAY, secure_cookie=True)
        with TestClient(app, base_url="https://testserver") as client:
            response = client.post("/api/session")
            self.assertIn("Secure", response.headers["set-cookie"])
            self.assertEqual(client.get("/api/puzzles/daily").status_code, 200)

    def test_first_sign_in_keeps_the_anonymous_games_and_leaves_a_new_anonymous_player(self):
        anonymous = {"status": "ready", "signed_in": False, "username": None}
        self.assertEqual(self.client.post("/api/session").json(), anonymous)
        self.guess("Albert Einstein")
        self.assertRedirect(self.sign_in("alice"), "/?signed_in=new")
        session = self.client.post("/api/session").json()
        self.assertTrue(session["signed_in"])
        self.assertRegex(session["username"], r"^[A-Z][a-z]+ [A-Z][a-z]+$")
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

    def test_sign_in_without_a_valid_player_session_creates_one_first(self):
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

    def test_first_sign_in_with_an_id_token_claims_the_anonymous_player(self):
        self.guess("Albert Einstein")
        response = self.sign_in_with_id_token(self.id_token("alice"))
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(response.json(), {"status": "ready", "signed_in": True, "username": self.username(),
                                           "first_sign_in": True})
        self.assertRegex(self.username(), r"^[A-Z][a-z]+ [A-Z][a-z]+$")
        self.assertEqual(self.client.get("/api/daily-record").json()["won"], 1)
        self.assertEqual(self.client.post("/api/sign-out").status_code, 204)
        self.assertEqual(self.client.get("/api/daily-record").json()["played"], 0)

    def test_an_id_token_switches_to_the_player_who_signed_in_on_the_website(self):
        self.sign_in("alice")
        self.guess("Albert Einstein")
        with TestClient(self.app) as app:
            app.post("/api/session")
            self.guess("Adele", client=app)
            response = self.sign_in_with_id_token(self.id_token("alice", app), app)
            self.assertEqual(response.json(), {"status": "ready", "signed_in": True, "username": self.username(),
                                               "first_sign_in": False})
            self.assertEqual(app.get("/api/puzzles/daily").json()["status"], "won")
            app.post("/api/sign-out")
            self.assertEqual([guess["name"] for guess in app.get("/api/puzzles/daily").json()["guesses"]], ["Adele"])

    def test_sign_in_with_an_id_token_moves_todays_game_only_to_a_signed_in_player_without_one(self):
        self.sign_in_with_id_token(self.id_token("alice"))
        self.client.post("/api/sign-out")
        for name in ("Adele", "Rihanna"):
            with self.subTest(name), TestClient(self.app) as app:
                app.post("/api/session")
                self.guess(name, client=app)
                self.sign_in_with_id_token(self.id_token("alice", app), app)
                self.assertEqual([guess["name"] for guess in app.get("/api/puzzles/daily").json()["guesses"]],
                                 ["Adele"])

    def test_sign_in_with_an_id_token_replaces_the_cookie_so_the_id_token_works_once(self):
        old_token = self.client.cookies.get(COOKIE)
        id_token = self.id_token("alice")
        response = self.sign_in_with_id_token(id_token)
        for attribute in (COOKIE + "=", "HttpOnly", "Path=/api", "SameSite=lax"):
            self.assertIn(attribute, response.headers["set-cookie"])
        self.assertNotIn(self.client.cookies.get(COOKIE), (None, old_token))
        self.assertError(self.sign_in_with_id_token(id_token), 400, "sign_in_failed")
        with TestClient(self.app) as stale:
            stale.cookies.set(COOKIE, old_token, path="/api")
            self.assertError(self.sign_in_with_id_token(id_token, stale), 401, "session_required")

    def test_an_id_token_of_another_installation_is_refused(self):
        token = self.client.cookies.get(COOKIE)
        with TestClient(self.app) as other:
            other.post("/api/session")
            response = self.sign_in_with_id_token(self.id_token("alice", other))
        self.assertError(response, 400, "sign_in_failed")
        self.assertIsNone(response.headers.get("set-cookie"))
        self.assertEqual(self.client.cookies.get(COOKIE), token)
        self.assertFalse(self.client.post("/api/session").json()["signed_in"])

    def test_sign_in_with_an_id_token_needs_a_player_session(self):
        with TestClient(self.app) as client:
            self.assertError(self.sign_in_with_id_token("alice:nonce", client), 401, "session_required")
            client.cookies.set(COOKIE, "u" * 43, path="/api")
            self.assertError(self.sign_in_with_id_token(self.id_token("alice", client), client),
                             401, "session_required")

    def test_sign_out_keeps_the_token_and_needs_a_player_session(self):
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

    def test_sign_in_is_unavailable_without_google_configuration(self):
        with patch.dict(os.environ, NO_GOOGLE):
            app = create_app(self.engine, today=lambda: DAY, secure_cookie=False)
        with TestClient(app) as client:
            client.post("/api/session")
            for path in ("/api/sign-in/google", "/api/sign-in/google/callback?code=x&state=y"):
                self.assertRedirect(client.get(path, follow_redirects=False), "/?sign_in_error=sign_in_unavailable")
            self.assertError(self.sign_in_with_id_token(self.id_token("alice", client), client),
                             503, "sign_in_unavailable")

    def test_partial_google_configuration_refuses_to_start(self):
        with patch.dict(os.environ, {**NO_GOOGLE, "GOOGLE_CLIENT_ID": "client-id"}):
            with self.assertRaisesRegex(ValueError, "GOOGLE_CLIENT_SECRET"):
                create_app(self.engine, today=lambda: DAY, secure_cookie=False)

    def test_google_sign_in_asks_for_the_openid_scope_with_pkce(self):
        with patch.dict(os.environ, GOOGLE):
            url = urlsplit(google_sign_in_from_environment().authorization_url("the-state", "the-challenge"))
        self.assertEqual(url.netloc, "accounts.google.com")
        self.assertEqual(parse_qs(url.query), {
            "client_id": ["client-id"], "redirect_uri": ["https://pixle.example/api/sign-in/google/callback"],
            "response_type": ["code"], "scope": ["openid"], "state": ["the-state"],
            "code_challenge": ["the-challenge"], "code_challenge_method": ["S256"],
        })

    def test_google_sign_in_accepts_only_a_genuine_id_token_for_this_client_and_nonce(self):
        def signer():
            key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
            public_key = key.public_key().public_bytes(serialization.Encoding.PEM,
                                                       serialization.PublicFormat.SubjectPublicKeyInfo)
            private_key = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.TraditionalOpenSSL,
                                            serialization.NoEncryption())
            return crypt.RSASigner.from_string(private_key, "key-id"), public_key.decode()

        google_signer, google_key = signer()
        forger, _ = signer()
        now = int(time.time())
        claims = {"iss": "https://accounts.google.com", "aud": "client-id", "sub": "alice", "nonce": "the-nonce",
                  "iat": now, "exp": now + 3600}
        no_nonce = {name: value for name, value in claims.items() if name != "nonce"}
        refused = {
            "wrong nonce": jwt.encode(google_signer, {**claims, "nonce": "another"}),
            "no nonce": jwt.encode(google_signer, no_nonce),
            "another client": jwt.encode(google_signer, {**claims, "aud": "another-client"}),
            "another issuer": jwt.encode(google_signer, {**claims, "iss": "https://issuer.example"}),
            "expired": jwt.encode(google_signer, {**claims, "iat": now - 7200, "exp": now - 3600}),
            "forged": jwt.encode(forger, claims),
            "unreadable": b"not-a-token",
        }

        def certificates(*_, **__):
            return SimpleNamespace(status=200, data=json.dumps({"key-id": google_key}).encode())

        with patch.dict(os.environ, GOOGLE), \
                patch("backend.app.players.sign_in.GoogleTransport", return_value=certificates):
            google = google_sign_in_from_environment()
            genuine = jwt.encode(google_signer, claims).decode()
            self.assertEqual(google.verified_id_token_subject(genuine, "the-nonce"), "alice")
            for case, token in refused.items():
                with self.subTest(case), self.assertRaises(ApiError) as raised:
                    google.verified_id_token_subject(token.decode(), "the-nonce")
                self.assertEqual((raised.exception.status_code, raised.exception.code), (400, "sign_in_failed"))
