import type { FinishedGame, Game, Pending, Person, PracticeKind } from "./api";

/** Rules and formatting for a round, free of React and network code. */

/** Which image is shown: a reveal level, or the original portrait after the round. */
export type Preview = "original" | number;

export const MAX_SUGGESTIONS = 7;
const WORD_SEPARATOR = /[^\p{L}\p{N}]+/u;

export function normalize(value: string) {
  return value.normalize("NFKD").replace(/\p{M}/gu, "").toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");
}

export function isFinished(game: Game): game is FinishedGame {
  return game.status !== "playing";
}

export function hasGuessed(guesses: Game["guesses"], name: string) {
  return guesses.some((guess) => !guess.skipped && normalize(guess.name) === normalize(name));
}

/**
 * Suggests people whose name parts start with the typed parts, in order.
 * "albert e" matches "Albert Einstein", "han" matches "Tom Hanks", "ank" matches nobody.
 */
export function matchPeople(query: string, people: Person[], guesses: Game["guesses"]): Person[] {
  const queryParts = query.split(WORD_SEPARATOR).map(normalize).filter(Boolean);
  if (!queryParts.length) return [];
  return people.filter((person) => {
    const nameParts = person.name.split(WORD_SEPARATOR).map(normalize);
    const nameMatches = nameParts.some((_, start) => queryParts.every((part, index) =>
      nameParts[start + index]?.startsWith(part) ?? false
    ));
    return nameMatches && !hasGuessed(guesses, person.name);
  }).slice(0, MAX_SUGGESTIONS);
}

/** Identifies one round: the daily puzzle, or one practice game. */
export function roundKey(game: Game) {
  return `${game.puzzle_id}:${game.practice_id ?? ""}`;
}

export function practiceKind(game: Game | null): PracticeKind | null {
  if (game?.mode !== "practice") return null;
  return game.puzzle_id.startsWith("practice-") ? "random" : "mosaic";
}

/** Creates a guess with a fresh idempotency key. */
export function createAttempt(game: Game, guess: string): Pending {
  const request_id = crypto.randomUUID();
  if (game.mode === "daily") return { mode: "daily", date: game.date, guess, request_id };
  return { mode: "practice", practice_id: game.practice_id, guess, request_id };
}

/** Time left until the next daily puzzle at UTC midnight, e.g. "3h 07m 05s". */
export function formatCountdown(now: number) {
  const date = new Date(now);
  const nextUtcMidnight = Date.UTC(date.getUTCFullYear(), date.getUTCMonth(), date.getUTCDate() + 1);
  const remaining = Math.max(0, Math.floor((nextUtcMidnight - now) / 1000));
  const hours = Math.floor(remaining / 3600);
  const minutes = Math.floor((remaining % 3600) / 60).toString().padStart(2, "0");
  const seconds = (remaining % 60).toString().padStart(2, "0");
  return `${hours}h ${minutes}m ${seconds}s`;
}

export function formatPuzzleDate(date: string) {
  return new Date(`${date}T12:00:00Z`).toLocaleDateString("en", {
    month: "short", day: "numeric", year: "numeric", timeZone: "UTC",
  });
}
