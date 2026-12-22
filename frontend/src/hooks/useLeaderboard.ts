import { useEffect, useState } from "react";
import { errorMessage, gameApi, type Leaderboard, type Session } from "../api";

/** Loads the leaderboard once there is a browser session, which its request needs, and again when the session changes,
 * so that a new username shows in the player's own row. */
export function useLeaderboard(session: Session | null) {
  const [leaderboard, setLeaderboard] = useState<Leaderboard | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!session) return;
    void (async () => {
      try {
        setLeaderboard(await gameApi.leaderboard());
        setError("");
      } catch (failure) {
        setError(errorMessage(failure));
      }
    })();
  }, [session]);

  return { leaderboard, error };
}
