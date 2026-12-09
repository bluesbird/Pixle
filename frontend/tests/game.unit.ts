import { expect, test } from "@playwright/test";
import type { Game } from "../src/api";
import {
  createAttempt, formatCountdown, hasGuessed, matchPeople, MAX_SUGGESTIONS, normalize, practiceKind,
} from "../src/game";

const people = [
  { id: "adele", name: "Adele" },
  { id: "albert-einstein", name: "Albert Einstein" },
  { id: "beyonce", name: "Beyoncé" },
  { id: "taylor-swift", name: "Taylor Swift" },
  { id: "tom-hanks", name: "Tom Hanks" },
];
const names = (query: string, guesses: Game["guesses"] = []) =>
  matchPeople(query, people, guesses).map((person) => person.name);

const level = { level: 1, grid: 8, width: 768, height: 768, url: "/puzzles/bbde88819742bd384112a358/level-01.jpg" };
const daily: Game = {
  date: "2026-10-28", puzzle_id: "bbde88819742bd384112a358", mode: "daily", status: "playing",
  attempts: 0, max_attempts: 5, level, levels: [level], guesses: [],
  credits_url: "/puzzles/bbde88819742bd384112a358/credits.md",
};
const practiceId = "abcdef0123456789abcdef0123456789";

test.describe("normalize", () => {
  test("ignores case, accents and punctuation", () => {
    expect(normalize("Beyoncé")).toBe("beyonce");
    expect(normalize("  O'Neal-Smith ")).toBe("onealsmith");
  });
});

test.describe("matchPeople", () => {
  test("matches the start of any name part", () => {
    expect(names("t")).toEqual(["Taylor Swift", "Tom Hanks"]);
    expect(names("han")).toEqual(["Tom Hanks"]);
  });

  test("matches consecutive name parts in order", () => {
    expect(names("albert e")).toEqual(["Albert Einstein"]);
    expect(names("albert einstein")).toEqual(["Albert Einstein"]);
    expect(names("albert z")).toEqual([]);
    expect(names("einstein albert")).toEqual([]);
  });

  test("does not match inside a name part", () => {
    expect(names("o")).toEqual([]);
    expect(names("ank")).toEqual([]);
  });

  test("ignores accents and returns nothing for an empty query", () => {
    expect(names("beyonce")).toEqual(["Beyoncé"]);
    expect(names("  ")).toEqual([]);
  });

  test("leaves out people who were already guessed", () => {
    expect(names("t", [{ attempt: 1, name: "Tom Hanks", correct: false }])).toEqual(["Taylor Swift"]);
  });

  test("limits the number of suggestions", () => {
    const many = Array.from({ length: 10 }, (_, index) => ({ id: `p${index}`, name: `Sam ${index}` }));
    expect(matchPeople("sam", many, [])).toHaveLength(MAX_SUGGESTIONS);
  });
});

test.describe("hasGuessed", () => {
  test("compares normalized names", () => {
    expect(hasGuessed([{ attempt: 1, name: "Beyoncé", correct: false }], "beyonce")).toBe(true);
    expect(hasGuessed([], "Adele")).toBe(false);
  });
});

test.describe("practiceKind", () => {
  test("tells random faces from mosaic practice", () => {
    expect(practiceKind(null)).toBeNull();
    expect(practiceKind(daily)).toBeNull();
    expect(practiceKind({ ...daily, mode: "practice", practice_id: practiceId })).toBe("mosaic");
    expect(practiceKind({ ...daily, mode: "practice", practice_id: practiceId, puzzle_id: "practice-abcdef0123456789" }))
      .toBe("random");
  });
});

test.describe("createAttempt", () => {
  test("gives each daily guess a fresh request ID", () => {
    const first = createAttempt(daily, "Adele");
    const second = createAttempt(daily, "Adele");
    expect(first).toMatchObject({ mode: "daily", date: "2026-10-28", guess: "Adele" });
    expect(first?.request_id).toMatch(/^[0-9a-f-]{36}$/);
    expect(first?.request_id).not.toBe(second?.request_id);
  });

  test("targets the practice round, and refuses one without an ID", () => {
    expect(createAttempt({ ...daily, mode: "practice", practice_id: practiceId }, "Adele"))
      .toMatchObject({ mode: "practice", practice_id: practiceId, guess: "Adele" });
    expect(createAttempt({ ...daily, mode: "practice" }, "Adele")).toBeNull();
  });
});

test.describe("formatCountdown", () => {
  test("counts down to the next UTC midnight", () => {
    expect(formatCountdown(Date.UTC(2026, 9, 28, 20, 52, 55))).toBe("3h 07m 05s");
    expect(formatCountdown(Date.UTC(2026, 9, 28, 0, 0, 0))).toBe("24h 00m 00s");
    expect(formatCountdown(Date.UTC(2026, 11, 31, 23, 59, 59))).toBe("0h 00m 01s");
  });
});
