import { useEffect, useRef, useState } from "react";
import { ApiError, errorMessage, gameApi, type Game, type Pending, type Person, type PracticeKind, type Stats } from "../api";
import { createAttempt, hasGuessed, isFinished, normalize } from "../game";
import { usePendingSubmission } from "./usePendingSubmission";

/** Status codes after which a saved guess can never succeed and is dropped, e.g. an expired round (404). */
const FINAL_FAILURES = [401, 404, 409, 422];

/** Loads the current round and the player's record, and plays turns against the API. */
export function useGame({ autoLoad }: { autoLoad: boolean }) {
  const [game, setGame] = useState<Game | null>(null);
  const [people, setPeople] = useState<Person[]>([]);
  const [stats, setStats] = useState<Stats | null>(null);
  const [statsError, setStatsError] = useState("");
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const { pending, remember, restore, storageError } = usePendingSubmission();
  const inFlight = useRef(false);

  async function reloadStats() {
    try {
      setStats(await gameApi.stats());
      setStatsError("");
    } catch (failure) {
      setStatsError(errorMessage(failure));
    }
  }

  async function load() {
    setLoading(true);
    setError("");
    try {
      await gameApi.startSession();
      setPeople(await gameApi.people());
      let daily: Game | null = null;
      try {
        daily = await gameApi.daily();
        setGame(daily);
      } catch (failure) {
        if (!(failure instanceof ApiError && failure.code === "puzzle_not_found")) throw failure;
        setGame(null);
        setError(errorMessage(failure));
      }
      if (restore(daily)) setNotice("A submission is awaiting confirmation. Retry it safely below.");
      void reloadStats();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    if (autoLoad) void load();
  }, []);

  /** Runs one API call that returns the new round, one at a time; returns whether it succeeded. */
  async function update(action: () => Promise<Game>, onFailure?: (failure: unknown) => void) {
    if (inFlight.current) return false;
    inFlight.current = true;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const next = await action();
      setGame(next);
      if (next.mode === "daily" && isFinished(next)) void reloadStats();
      return true;
    } catch (failure) {
      onFailure?.(failure);
      setError(errorMessage(failure));
      return false;
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  }

  /** Saves the guess until the server answers it for good, then sends it. */
  function send(attempt: Pending) {
    remember(attempt);
    return update(async () => {
      const next = await gameApi.guess(attempt);
      remember(null);
      return next;
    }, (failure) => {
      if (failure instanceof ApiError && FINAL_FAILURES.includes(failure.status)) remember(null);
    });
  }

  /** Submits a new guess with a fresh request ID. */
  async function submitGuess(input: string) {
    if (!game || loading || inFlight.current) return false;
    const guess = input.trim();
    if (!normalize(guess)) {
      setError("Enter a person's name first.");
      return false;
    }
    if (hasGuessed(game.guesses, guess)) {
      setError("You have already guessed this person. Try another name.");
      return false;
    }
    return send(createAttempt(game, guess));
  }

  /** Resends the pending guess with its original request ID. */
  async function retryPending() {
    if (!pending || loading || inFlight.current) return false;
    return send(pending);
  }

  async function skip() {
    if (!game || isFinished(game)) return false;
    return update(() => gameApi.skip(game, crypto.randomUUID()));
  }

  async function startPractice(kind: PracticeKind) {
    remember(null);
    await update(() => gameApi.startPractice(kind));
  }

  /** Reloads the current round; an expired practice round falls back to today's puzzle. */
  async function refresh() {
    if (game?.mode === "practice") {
      const practiceId = game.practice_id;
      let expired = false;
      await update(() => gameApi.practice(practiceId), (failure) => {
        expired = failure instanceof ApiError && failure.code === "practice_not_found";
      });
      if (!expired) return;
    }
    await load();
  }

  return {
    game, people, stats, statsError, loading, busy, error, notice, pending, storageError,
    clearError: () => setError(""),
    submitGuess, retryPending, skip, startPractice, refresh, reloadStats,
  };
}

export type GameState = ReturnType<typeof useGame>;
