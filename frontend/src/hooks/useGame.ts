import { useEffect, useRef, useState } from "react";
import {
  ApiError, errorMessage, errorText, gameApi,
  type DailyRecord, type Game, type Pending, type Person, type PracticeKind, type Session,
} from "../api";
import { createGuess, hasGuessed, isFinished, normalize } from "../game";
import { usePendingSubmission } from "./usePendingSubmission";

/** Status codes after which a saved guess can never succeed and is dropped, e.g. an expired practice game (404). */
const FINAL_FAILURES = [401, 404, 409, 422];

/** Loads the browser session and, if `loadGame`, the current game and the player's daily record. Plays guesses against
 * the API. */
export function useGame({ loadGame }: { loadGame: boolean }) {
  const [session, setSession] = useState<Session | null>(null);
  const [welcome, setWelcome] = useState(false);
  const [game, setGame] = useState<Game | null>(null);
  const [people, setPeople] = useState<Person[]>([]);
  const [dailyRecord, setDailyRecord] = useState<DailyRecord | null>(null);
  const [dailyRecordError, setDailyRecordError] = useState("");
  const [loading, setLoading] = useState(loadGame);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const { pending, remember, restore, storageError } = usePendingSubmission();
  const inFlight = useRef(false);

  async function reloadDailyRecord() {
    try {
      setDailyRecord(await gameApi.dailyRecord());
      setDailyRecordError("");
    } catch (failure) {
      setDailyRecordError(errorMessage(failure));
    }
  }

  async function load(initialError = "") {
    setLoading(true);
    setError(initialError);
    try {
      setSession(await gameApi.startSession());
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
      void reloadDailyRecord();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setLoading(false);
    }
  }

  async function loadSession() {
    try {
      setSession(await gameApi.startSession());
    } catch (failure) {
      setError(errorMessage(failure));
    }
  }

  useEffect(() => {
    if (!loadGame) {
      void loadSession();
      return;
    }
    const { error, welcome, practice } = takeQuery();
    setWelcome(welcome);
    void (async () => {
      await load(error);
      if (practice) await startPractice(practice);
    })();
  }, []);

  /** Runs one API call that returns the new game state, one at a time; returns whether it succeeded. */
  async function update(action: () => Promise<Game>, onFailure?: (failure: unknown) => void) {
    if (inFlight.current) return false;
    inFlight.current = true;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const next = await action();
      setGame(next);
      if (next.mode === "daily" && isFinished(next)) void reloadDailyRecord();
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
  function send(pending: Pending) {
    remember(pending);
    return update(async () => {
      const next = await gameApi.guess(pending);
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
    return send(createGuess(game, guess));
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

  /** Reloads the current game; an expired practice game falls back to today's puzzle. */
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

  /** Signs out or deletes the account, then reloads so that nothing of the signed-in player's games stays on screen.
   * The pending guess goes first, so it is never retried as the browser's anonymous player. */
  async function leave(action: () => Promise<void>) {
    remember(null);
    try {
      await action();
      window.location.reload();
    } catch (failure) {
      setError(errorMessage(failure));
    }
  }

  /** Changes the signed-in player's username. Throws, so that the form can say why a name was refused. */
  async function changeUsername(username: string) {
    setSession(await gameApi.changeUsername(username));
  }

  return {
    session, welcome, game, people, dailyRecord, dailyRecordError, loading, busy, error, notice, pending, storageError,
    clearError: () => setError(""),
    /** Drops the pending guess before the sign-in navigation, so it is never retried as another player. */
    prepareSignIn: () => remember(null),
    submitGuess, retryPending, skip, startPractice, refresh, reloadDailyRecord, changeUsername,
    signOut: () => leave(gameApi.signOut),
    deleteAccount: () => leave(gameApi.deleteAccount),
  };
}

export type GameState = ReturnType<typeof useGame>;

/** Takes what the address asks of the game page, and removes it so a reload does not repeat it: what the sign-in
 * redirect reports (an error code, or that a new player signed in), or a practice game picked on another page. */
function takeQuery() {
  const query = new URLSearchParams(window.location.search);
  const code = query.get("sign_in_error");
  const welcome = query.get("signed_in") === "new";
  const kind = query.get("practice");
  const practice: PracticeKind | null = kind === "pixelated" || kind === "mosaic" ? kind : null;
  if (code !== null || welcome || practice) history.replaceState(null, "", window.location.pathname);
  return { error: code === null ? "" : errorText(0, code), welcome, practice };
}
