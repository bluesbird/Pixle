import type { Page } from "@playwright/test";

export const puzzleId = "bbde88819742bd384112a358";
const people = [
  { id: "adele", name: "Adele" },
  { id: "albert-einstein", name: "Albert Einstein" },
  { id: "beyonce", name: "Beyonce" },
  { id: "rihanna", name: "Rihanna" },
  { id: "taylor-swift", name: "Taylor Swift" },
  { id: "tom-hanks", name: "Tom Hanks" },
];
const tinyImage = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO7+qfkAAAAASUVORK5CYII=", "base64");

type Submission = { guess: string; request_id: string };
type MockGuess = { number: number; skipped: false; name: string; correct: boolean } |
  { number: number; skipped: true; correct: false };
type MockLevel = { level: number; grid: number; width: number; height: number; url: string };
type MockLeaderboardRow = { rank: number; username: string; played: number; won: number; total_score: number; win_streak: number };
export type MockLeaderboard = { rows: MockLeaderboardRow[]; own_rank: number | null };

/** The one username the mocked server says another player already has. */
export const takenUsername = "Brave Falcon";

/** A leaderboard row whose points fall with its rank. */
export function boardRow(rank: number, username: string): MockLeaderboardRow {
  return { rank, username, played: 10, won: 8, total_score: 5000 - rank * 50, win_streak: 2 };
}

/** One mocked game: the guess rules both modes share, as the server applies them. */
function mockGame(targetId: string) {
  const guesses: MockGuess[] = [];
  const requests = new Set<string>();
  return {
    guesses,
    reset() {
      guesses.length = 0;
      requests.clear();
    },
    skip(requestId: string) {
      if (requests.has(requestId)) return;
      guesses.push({ number: guesses.length + 1, skipped: true, correct: false });
      requests.add(requestId);
    },
    /** Records a new guess, or returns the error response the server would send. */
    guess(body: Submission): { status: number; json: object } | "recorded" | "replayed" {
      if (requests.has(body.request_id)) return "replayed";
      const person = people.find((p) => p.name.toLowerCase() === body.guess.toLowerCase());
      if (!person) return { status: 422, json: { detail: "Unknown", code: "unknown_person" } };
      if (guesses.some((g) => !g.skipped && g.name === person.name)) {
        return { status: 409, json: { detail: "Duplicate", code: "already_guessed" } };
      }
      guesses.push({ number: guesses.length + 1, skipped: false, name: person.name, correct: person.id === targetId });
      requests.add(body.request_id);
      return "recorded";
    },
    view(levels: MockLevel[]) {
      const won = guesses.at(-1)?.correct ?? false;
      const status = won ? "won" : guesses.length === 5 ? "lost" : "playing";
      const level = Math.min(status === "playing" ? guesses.length + 1 : Math.max(1, guesses.length), 5);
      return { status, guesses_used: guesses.length, max_guesses: 5, level: levels[level - 1], levels, guesses };
    },
  };
}

export async function mockApi(page: Page, options: {
  empty?: boolean; commitAndDrop?: boolean; username?: string; leaderboard?: MockLeaderboard;
} = {}) {
  const daily = mockGame("albert-einstein");
  const practiceTarget = "tom-hanks";
  const practiceGame = mockGame(practiceTarget);
  const submissions: Submission[] = [];
  const practiceId = "abcdef0123456789abcdef0123456789";
  let username = options.username ?? null;
  let signOuts = 0;
  let deletes = 0;
  let dropped = false;
  let failDaily = false;
  let practiceExpired = false;
  const levels = [8, 12, 24, 48, 96].map((grid, index) => ({
    level: index + 1, grid, width: 768, height: 768, url: `/puzzles/${puzzleId}/level-0${index + 1}.jpg`,
  }));
  const practiceLevels = levels.map((level) => ({ ...level, url: `/api/practice/${practiceId}/level-0${level.level}.jpg` }));
  await page.route(`**/puzzles/${puzzleId}/level-*.jpg*`, (route) => {
    route.fulfill({ status: 200, body: tinyImage, contentType: "image/png" });
  });
  const current = () => {
    const state = daily.view(levels);
    return {
      date: "2026-10-28", puzzle_id: puzzleId, mode: "daily", ...state, credits_url: `/puzzles/${puzzleId}/credits.md`,
      ...(state.status === "playing" ? {} : {
        target_name: "Albert Einstein", score: state.status === "won" ? (6 - state.guesses_used) * 100 : 0,
        portrait_url: "/api/people/albert-einstein/portrait",
      }),
    };
  };
  const practice = () => {
    const state = practiceGame.view(practiceLevels);
    return {
      date: "2026-10-28", puzzle_id: "practice-abcdef0123456789", mode: "practice", practice_id: practiceId,
      pixelated_levels: practiceLevels, ...state, credits_url: "/api/people",
      ...(state.status === "playing" ? {} : { target_name: "Tom Hanks", portrait_url: `/api/people/${practiceTarget}/portrait` }),
    };
  };
  await page.route("**/api/**", async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname === "/api/session") {
      return route.fulfill({ json: { status: "ready", signed_in: username !== null, username } });
    }
    if (url.pathname === "/api/sign-in/google") {
      username = "Sleepy Otter";
      return route.fulfill({ status: 303, headers: { location: "/" } });
    }
    if (url.pathname === "/api/sign-out" && route.request().method() === "POST") {
      signOuts += 1;
      username = null;
      return route.fulfill({ status: 204 });
    }
    if (url.pathname === "/api/me/delete" && route.request().method() === "POST") {
      deletes += 1;
      username = null;
      return route.fulfill({ status: 204 });
    }
    if (url.pathname === "/api/me/username" && route.request().method() === "POST") {
      const wanted = (route.request().postDataJSON() as { username: string }).username.trim().split(/\s+/).join(" ");
      if (wanted.toLowerCase() === takenUsername.toLowerCase()) {
        return route.fulfill({ status: 409, json: { detail: "Another player has this username", code: "username_taken" } });
      }
      if (wanted.length < 3) {
        return route.fulfill({ status: 422, json: { detail: "Invalid username", code: "username_invalid" } });
      }
      if (wanted.toLowerCase() === "admin") {
        return route.fulfill({ status: 422, json: { detail: "Not allowed", code: "username_not_allowed" } });
      }
      username = wanted;
      return route.fulfill({ json: { status: "ready", signed_in: true, username } });
    }
    if (url.pathname.startsWith(`/api/practice/${practiceId}/level-`)) {
      return route.fulfill({ status: 200, body: tinyImage, contentType: "image/png" });
    }
    if (url.pathname.startsWith("/api/people/") && url.pathname.endsWith("/portrait")) {
      return route.fulfill({ status: 200, body: tinyImage, contentType: "image/png" });
    }
    if (url.pathname === "/api/people") return route.fulfill({ json: people });
    if (url.pathname === "/api/daily-record") {
      return route.fulfill({ json: {
        played: current().status === "playing" ? 0 : 1,
        won: current().status === "won" ? 1 : 0, total_score: current().score ?? 0,
        win_streak: current().status === "won" ? 1 : 0,
      } });
    }
    if (url.pathname === "/api/leaderboard") return route.fulfill({ json: options.leaderboard ?? { rows: [], own_rank: null } });
    if (url.pathname === "/api/puzzles/daily") {
      if (options.empty) return route.fulfill({ status: 404, json: { detail: "No puzzle", code: "puzzle_not_found" } });
      if (failDaily) return route.fulfill({ status: 503, json: { detail: "Unavailable" } });
      return route.fulfill({ json: current() });
    }
    if (url.pathname === "/api/practice/pixelated") {
      practiceGame.reset();
      return route.fulfill({ json: practice() });
    }
    if (url.pathname === "/api/practice/mosaic") {
      practiceGame.reset();
      const today = current();
      return route.fulfill({ json: {
        ...today,
        mode: "practice",
        practice_id: practiceId,
        pixelated_levels: practiceLevels,
        status: "playing",
        guesses_used: 0,
        level: today.levels[0],
        guesses: [],
        score: undefined,
        target_name: undefined,
        portrait_url: undefined,
      } });
    }
    if (practiceExpired && url.pathname.startsWith(`/api/practice/${practiceId}`)) {
      return route.fulfill({ status: 404, json: { detail: "Practice game not found", code: "practice_not_found" } });
    }
    if (url.pathname === `/api/practice/${practiceId}`) return route.fulfill({ json: practice() });
    if (url.pathname.endsWith("/skip")) {
      const body = route.request().postDataJSON() as { request_id: string };
      submissions.push({ guess: "__skip__", request_id: body.request_id });
      if (url.pathname === `/api/practice/${practiceId}/skip`) {
        practiceGame.skip(body.request_id);
        return route.fulfill({ json: practice() });
      }
      daily.skip(body.request_id);
      return route.fulfill({ json: current() });
    }
    if (url.pathname.endsWith("/guesses")) {
      const body = route.request().postDataJSON() as Submission;
      submissions.push(body);
      const practiceGuess = url.pathname === `/api/practice/${practiceId}/guesses`;
      const outcome = (practiceGuess ? practiceGame : daily).guess(body);
      if (typeof outcome === "object") return route.fulfill(outcome);
      if (!practiceGuess && outcome === "recorded" && options.commitAndDrop && !dropped) {
        dropped = true;
        return route.abort("failed");
      }
      return route.fulfill({ json: practiceGuess ? practice() : current() });
    }
    return route.fulfill({ status: 404 });
  });
  return {
    submissions, guesses: daily.guesses,
    signOuts: () => signOuts,
    deletes: () => deletes,
    setFailDaily: (value: boolean) => { failDaily = value; },
    expirePractice: () => { practiceExpired = true; },
  };
}

export async function guess(page: Page, name: string) {
  await page.getByRole("combobox", { name: "Your guess" }).fill(name);
  await page.getByRole("button", { name: "Make a guess" }).click();
}

export async function startPractice(page: Page, name: "Pixelated" | "Mosaic") {
  await page.getByRole("button", { name: "Practice", exact: true }).click();
  await page.getByRole("button", { name, exact: true }).click();
}

export async function openGame(page: Page, path = "/") {
  await page.goto(path);
  const gotIt = page.getByRole("button", { name: "Got it" });
  if (await gotIt.isVisible()) {
    await gotIt.click();
  }
}

export function boardRowOf(page: Page, username: string) {
  return page.getByRole("row").filter({ has: page.getByText(username, { exact: true }) });
}
