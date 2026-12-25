"""The leaderboard: signed-in players ranked by their total score from daily games, all time."""

from collections import defaultdict

from fastapi import Request
from sqlalchemy import Float, cast, func, or_, select

from backend.app.context import AppContext
from backend.app.database import Game, LinkedIdentity, Player, Score
from backend.app.games.rules import win_streak
from backend.app.players.browser_sessions import browser_session
from backend.app.schemas import LeaderboardOutput, LeaderboardRow


TOP = 50


class LeaderboardService:
    def __init__(self, context: AppContext):
        self.context = context

    def leaderboard(self, request: Request, session) -> LeaderboardOutput:
        """The top players, then the current signed-in player's row if it ranks below them. Only finished daily
        games have a score, so practice games and unfinished games never count."""
        own_player_id = browser_session(session, request).signed_in_player_id
        played = func.count(Score.game_id)
        total_score = func.sum(Score.score)
        ranked = (
            select(
                Player.id, Player.username, played.label("played"),
                func.count(Game.id).filter(Game.status == "won").label("won"),
                total_score.label("total_score"),
                func.row_number().over(order_by=(
                    total_score.desc(), (cast(total_score, Float) / played).desc(), Player.username_key,
                )).label("rank"),
            )
            .join(LinkedIdentity, LinkedIdentity.player_id == Player.id)
            .join(Game, Game.player_id == Player.id)
            .join(Score, Score.game_id == Game.id)
            .group_by(Player.id)
            .subquery()
        )
        rows = session.execute(
            select(ranked).where(or_(ranked.c.rank <= TOP, ranked.c.id == own_player_id)).order_by(ranked.c.rank)
        ).all()
        statuses = defaultdict(dict)
        for player_id, puzzle_date, status in session.execute(
                select(Game.player_id, Game.puzzle_date, Game.status)
                .where(Game.player_id.in_([row.id for row in rows]))):
            statuses[player_id][puzzle_date] = status
        today = self.context.current_date()
        return LeaderboardOutput(
            rows=[LeaderboardRow(rank=row.rank, username=row.username, played=row.played, won=row.won,
                                 total_score=row.total_score, win_streak=win_streak(statuses[row.id], today))
                  for row in rows],
            own_rank=next((row.rank for row in rows if row.id == own_player_id), None),
        )
