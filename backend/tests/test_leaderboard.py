from datetime import timedelta

from fastapi.testclient import TestClient
from sqlalchemy.orm import Session

from backend.app.database import Game, LinkedIdentity, Player, Score
from backend.tests.support import ApiTestCase, DAY


class LeaderboardTests(ApiTestCase):
    def signed_in_browser(self, subject, username):
        """A new browser signed in as the Google account `subject`, renamed to `username`."""
        client = TestClient(self.app)
        client.__enter__()
        self.addCleanup(client.__exit__, None, None, None)
        self.sign_in(subject, client)
        self.assertEqual(self.change_username(username, client).status_code, 200)
        return client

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
