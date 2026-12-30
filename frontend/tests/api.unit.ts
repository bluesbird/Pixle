import { expect, test } from "@playwright/test";
import { errorText, gameSchema } from "../src/api";

test.describe("errorText", () => {
  test("picks the message by error code", () => {
    expect(errorText(404, "practice_not_found")).toContain("practice game has expired");
    expect(errorText(404, "puzzle_not_found")).toContain("No puzzle is available");
    expect(errorText(409, "already_guessed")).toContain("already guessed this person");
    expect(errorText(404, "image_not_found")).toContain("picture for this game is missing");
  });

  test("falls back to the status for missing or unknown codes", () => {
    expect(errorText(401)).toContain("session is unavailable");
    expect(errorText(422, "something_new")).toContain("Choose a name");
    expect(errorText(404)).toContain("could not be found");
  });

  test("treats anything else as a temporary outage", () => {
    expect(errorText(500)).toContain("temporarily unavailable");
    expect(errorText(503, "database_unavailable")).toContain("temporarily unavailable");
  });
});

test.describe("gameSchema", () => {
  const level = { level: 1, grid: 8, width: 768, height: 768, url: "/puzzles/bbde88819742bd384112a358/level-01.jpg" };
  const daily = {
    date: "2026-10-28", puzzle_id: "bbde88819742bd384112a358", mode: "daily", status: "playing",
    guesses_used: 0, max_guesses: 5, level, levels: [level], guesses: [],
    credits_url: "/puzzles/bbde88819742bd384112a358/credits.md",
  };
  const practice = {
    ...daily, mode: "practice", practice_id: "abcdef0123456789abcdef0123456789", pixelated_levels: daily.levels,
  };
  const reveal = { status: "lost", guesses_used: 5, target_name: "Tom Hanks", portrait_url: "/api/people/tom-hanks/portrait" };
  const accepts = (value: object) => gameSchema.safeParse(value).success;

  test("accepts the games the server sends", () => {
    expect(accepts(daily)).toBe(true);
    expect(accepts({ ...daily, ...reveal, score: 0 })).toBe(true);
    expect(accepts(practice)).toBe(true);
    expect(accepts({ ...practice, ...reveal })).toBe(true);
  });

  test("tells skips from named guesses", () => {
    const skip = { number: 1, skipped: true, correct: false };
    const guess = { number: 2, skipped: false, name: "Adele", correct: false };
    expect(accepts({ ...daily, guesses_used: 2, guesses: [skip, guess] })).toBe(true);
    expect(accepts({ ...daily, guesses_used: 1, guesses: [{ number: 1, name: "Adele", correct: false }] })).toBe(false);
    expect(accepts({ ...daily, guesses_used: 1, guesses: [{ ...guess, number: 1, name: undefined }] })).toBe(false);
  });

  test("requires a practice ID for practice games only", () => {
    expect(accepts({ ...daily, mode: "practice" })).toBe(false);
    expect(accepts({ ...daily, practice_id: practice.practice_id })).toBe(false);
  });

  test("requires the target's name and portrait once a game is finished, and only then", () => {
    expect(accepts({ ...practice, status: "won" })).toBe(false);
    expect(accepts({ ...daily, ...reveal })).toBe(false);
    expect(accepts({ ...practice, target_name: "Tom Hanks" })).toBe(false);
  });
});
