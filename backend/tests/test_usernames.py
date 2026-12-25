from unittest.mock import patch

from fastapi.testclient import TestClient
from sqlalchemy.orm import Session

from backend.app.database import Player
from backend.app.errors import ApiError, ErrorCode
from backend.app.manage import rename_player
from backend.tests.support import ApiTestCase


class UsernameTests(ApiTestCase):
    def test_usernames_are_unique_ignoring_case(self):
        with Session(self.engine) as session, session.begin():
            session.add(Player(username="Sleepy Otter", username_key="sleepy otter"))
        usernames = []
        with patch("backend.app.players.usernames.ADJECTIVES", ("sleepy",)), patch("backend.app.players.usernames.NOUNS", ("otter",)):
            for subject in ("alice", "bob"):
                with TestClient(self.app) as client:
                    self.assertRedirect(self.sign_in(subject, client), "/?signed_in=new")
                    usernames.append(client.post("/api/session").json()["username"])
        for username in usernames:
            self.assertRegex(username, r"^Sleepy Otter \d+$")
        self.assertNotEqual(usernames[0], usernames[1])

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
        for blocked in ("Supershit", "Fu ck", "Ass Hat", "Sex 99", "Admin", "Admin2", "PixleTeam", "Big Asshole",
                        "Nazis", "Hurensohn 7", "Fick dich", "Sh1t", "N1gger", "4dm1n", "H1tler 88"):
            with self.subTest(blocked=blocked):
                self.assertError(self.change_username(blocked), 422, "username_not_allowed")
        for innocent in ("Grape Classic", "Passionate Bass", "Peacock Sussex", "Badminton Titan", "Analyst",
                         "Fickle Therapist", "Ipswich Star", "Schwarzenegger", "Ana 1", "Player 455"):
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
