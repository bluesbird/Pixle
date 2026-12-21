import { useEffect, useState } from "react";
import { errorMessage, gameApi, type Leaderboard, type Session } from "../api";

/** Loads the leaderboard and whether the player looking at it is signed in. */
export function useLeaderboard() {
  const [session, setSession] = useState<Session | null>(null);
  const [leaderboard, setLeaderboard] = useState<Leaderboard | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    void (async () => {
      try {
        // A first-time visitor gets their browser session here, which the leaderboard request needs.
        setSession(await gameApi.startSession());
        setLeaderboard(await gameApi.leaderboard());
      } catch (failure) {
        setError(errorMessage(failure));
      }
    })();
  }, []);

  return { session, leaderboard, loading: leaderboard === null && !error, error };
}
