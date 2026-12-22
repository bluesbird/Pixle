import { Fragment } from "react";
import type { Leaderboard } from "./api";
import { WinStreak } from "./components/WinStreak";
import type { GameState } from "./hooks/useGame";
import { useLeaderboard } from "./hooks/useLeaderboard";

/** The leaderboard, with a sign-in link for an anonymous player and a hint for a signed-in player not yet ranked. */
export function LeaderboardPage({ play }: { play: GameState }) {
  const { session } = play;
  const { leaderboard, error: leaderboardError } = useLeaderboard(session);
  const error = play.error || leaderboardError;

  return <main className="leaderboard-page">
    <h1>Leaderboard</h1>
    {session?.signed_in && <p className="muted">Signed-in players ranked by their total score from daily puzzles.</p>}
    {!leaderboard && !error && <p role="status">Loading the leaderboard...</p>}
    {error && <div className="error-box" role="alert"><p>{error}</p></div>}
    {session && !session.signed_in && <p>
      <a href="/api/sign-in/google" onClick={play.prepareSignIn}>Sign in</a> to put your daily games on the leaderboard.
    </p>}
    {session?.signed_in && leaderboard?.own_rank === null && <p>Play a daily puzzle to get ranked.</p>}
    {leaderboard && (leaderboard.rows.length > 0 ?
      <div className="leaderboard-scroll" role="region" aria-label="Ranked players" tabIndex={0}>
        <LeaderboardTable leaderboard={leaderboard} />
      </div> :
      <p>No one is on the leaderboard yet.</p>)}
  </main>;
}

function AverageIcon() {
  return <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
    <circle cx="12" cy="12" r="7.5" />
    <path d="M3.5 20.5l17-17" />
  </svg>;
}

/** One row per ranked player. A gap row marks skipped ranks before an own row below the top 50. */
function LeaderboardTable({ leaderboard: { rows, own_rank } }: { leaderboard: Leaderboard }) {
  return <table className="leaderboard">
    <thead>
      <tr>
        <th scope="col">Rank</th>
        <th scope="col" className="leaderboard-player">Player</th>
        <th scope="col">Points</th>
        <th scope="col" className="leaderboard-detail" aria-label="Games played" title="Games played">G</th>
        <th scope="col" className="leaderboard-detail" aria-label="Win Rate" title="Win Rate">WR</th>
        <th scope="col" className="leaderboard-detail" aria-label="Avg. points per game" title="Avg. points per game">
          <AverageIcon />
        </th>
      </tr>
    </thead>
    <tbody>
      {rows.map((row, index) => <Fragment key={row.rank}>
        {index > 0 && row.rank > rows[index - 1].rank + 1 && <tr className="leaderboard-gap"><td colSpan={6}>…</td></tr>}
        <tr aria-current={row.rank === own_rank || undefined}>
          <td>{row.rank}</td>
          <td className="leaderboard-player"><span>{row.username}</span><WinStreak count={row.win_streak} /></td>
          <td>{row.total_score}</td>
          <td className="leaderboard-detail">{row.played}</td>
          <td className="leaderboard-detail">{Math.round(row.won / row.played * 100)}%</td>
          <td className="leaderboard-detail">{Math.round(row.total_score / row.played)}</td>
        </tr>
      </Fragment>)}
    </tbody>
  </table>;
}
