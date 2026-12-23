import { expect, test, type Page } from "@playwright/test";

const puzzleId = "bbde88819742bd384112a358";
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
type MockLeaderboard = { rows: MockLeaderboardRow[]; own_rank: number | null };

/** The one username the mocked server says another player already has. */
const takenUsername = "Brave Falcon";

/** A leaderboard row whose points fall with its rank. */
function boardRow(rank: number, username: string): MockLeaderboardRow {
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

async function mockApi(page: Page, options: {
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
      ...state, credits_url: "/api/people",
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

async function guess(page: Page, name: string) {
  await page.getByRole("combobox", { name: "Your guess" }).fill(name);
  await page.getByRole("button", { name: "Make a guess" }).click();
}

async function startPractice(page: Page, name: "Pixelated" | "Mosaic") {
  await page.getByRole("button", { name: "Practice", exact: true }).click();
  await page.getByRole("button", { name, exact: true }).click();
}

async function openGame(page: Page, path = "/") {
  await page.goto(path);
  const gotIt = page.getByRole("button", { name: "Got it" });
  if (await gotIt.isVisible()) {
    await gotIt.click();
  }
}

function winStreak(page: Page) {
  return page.getByRole("region", { name: "Your daily record" }).getByRole("img", { name: /^Win streak/ });
}

test("keyboard suggestions, reveals, completion, and reload", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
  await page.getByRole("combobox").fill("Tay");
  await page.getByRole("combobox").press("ArrowDown");
  await expect(page.getByRole("option", { name: "Taylor Swift" })).toHaveAttribute("aria-selected", "true");
  await page.getByRole("combobox").press("Enter");
  await page.getByRole("button", { name: "Make a guess" }).click();
  await expect(page.getByRole("img", { name: /detail level 2 of/i })).toBeVisible();
  await expect(page.getByText("Not quite", { exact: true })).toBeVisible();
  await page.reload();
  await expect(page.getByText("Taylor Swift", { exact: true })).toBeVisible();
  await guess(page, "Albert Einstein");
  await expect(page.getByRole("heading", { name: "Meet today's face." })).toBeFocused();
  const progressCorrect = page.locator(".progress .correct");
  const correctGuess = page.locator(".history .good-name");
  const progressColor = await progressCorrect.evaluate((element) => getComputedStyle(element).backgroundColor);
  await expect(correctGuess).toHaveCSS("color", progressColor);
  await expect(page.locator(".result .score")).toHaveText("400");
  await expect(winStreak(page)).toHaveText("1");
  await page.getByRole("button", { name: "Show detail level 1" }).click();
  await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
  await page.getByRole("button", { name: "THE BIG PICTURE" }).click();
  await expect(page.getByRole("img", { name: /original portrait/i })).toBeVisible();
  await expect(page.getByRole("link", { name: /Photo credits/ })).toHaveAttribute("href", `/puzzles/${puzzleId}/credits.md`);
  await page.reload();
  await expect(page.getByRole("heading", { name: "Meet today's face." })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test("committed but interrupted submissions retain UUID across reload", async ({ page }) => {
  const api = await mockApi(page, { commitAndDrop: true });
  await openGame(page);
  await guess(page, "Adele");
  await expect(page.getByRole("alert").filter({ hasText: "Connection interrupted" })).toBeVisible();
  await expect(page.getByRole("combobox")).toHaveValue("Adele");
  await page.reload();
  await page.getByRole("button", { name: "Retry pending guess" }).click();
  await expect(page.getByRole("button", { name: "Make a guess" })).toBeVisible();
  expect(api.submissions).toHaveLength(2);
  expect(api.submissions[0]).toEqual(api.submissions[1]);
  expect(api.guesses).toHaveLength(1);
});

test("a pending submission that finished the game can be confirmed after reload", async ({ page }) => {
  const api = await mockApi(page, { commitAndDrop: true });
  await openGame(page);
  await guess(page, "Albert Einstein");
  await expect(page.getByRole("alert").filter({ hasText: "Connection interrupted" })).toBeVisible();
  await page.reload();
  await expect(page.getByRole("heading", { name: "Meet today's face." })).toBeVisible();
  await page.getByRole("button", { name: "Confirm pending submission" }).click();
  await expect(page.getByRole("button", { name: "Confirm pending submission" })).toHaveCount(0);
  expect(api.submissions).toHaveLength(2);
  expect(api.submissions[0]).toEqual(api.submissions[1]);
  expect(api.guesses).toHaveLength(1);
});

test("five misses end the game and disable further guesses", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  for (const name of ["Adele", "Beyonce", "Rihanna", "Taylor Swift", "Tom Hanks"]) {
    await guess(page, name);
  }
  await expect(page.getByRole("heading", { name: "Meet today's face." })).toBeVisible();
  await expect(page.getByText("Albert Einstein", { exact: true })).toBeVisible();
  await expect(page.getByRole("combobox")).toHaveCount(0);
  await expect(page.locator(".result .score")).toHaveText("0");
  await expect(page.getByRole("definition")).toHaveText(["1", "0", "0"]);
  await expect(winStreak(page)).toHaveCount(0);
});

test("empty daily puzzle offers a clear retry without invented game state", async ({ page }) => {
  await mockApi(page, { empty: true });
  await openGame(page);
  await expect(page.getByRole("alert")).toContainText("No puzzle is available");
  await expect(page.getByRole("button", { name: "Refresh progress" })).toBeEnabled();
  await expect(page.getByRole("combobox")).toHaveCount(0);
  await startPractice(page, "Pixelated");
  await page.getByRole("combobox", { name: "Your guess" }).fill("A");
  await expect(page.getByRole("option", { name: "Adele" })).toBeVisible();
});

test("refresh failure preserves the current mosaic and guess history", async ({ page }) => {
  const api = await mockApi(page);
  await openGame(page);
  await guess(page, "Adele");
  await guess(page, "Unknown");
  await expect(page.locator(".error-box[role='alert']")).toContainText("Choose a name");
  api.setFailDaily(true);
  await page.getByRole("button", { name: "Refresh progress" }).click();
  await expect(page.locator(".error-box[role='alert']")).toContainText("temporarily unavailable");
  await expect(page.getByRole("img", { name: /detail level 2 of/i })).toBeVisible();
  await expect(page.getByText("Adele", { exact: true })).toBeVisible();
  await expect(page.getByRole("combobox")).toHaveValue("Unknown");
});

test("an expired practice game explains itself and refresh returns to the daily puzzle", async ({ page }) => {
  const api = await mockApi(page);
  await openGame(page);
  await startPractice(page, "Pixelated");
  await expect(page.getByText("Practice mode (unscored)")).toBeVisible();
  api.expirePractice();
  await guess(page, "Adele");
  await expect(page.locator(".error-box[role='alert']")).toContainText("This practice game has expired");
  await page.getByRole("button", { name: "Refresh progress" }).click();
  await expect(page.getByText("DAILY / UTC")).toBeVisible();
  await expect(page.locator(".error-box")).toHaveCount(0);
});

test("broken mosaic can be retried and no-match suggestions are explained", async ({ page }) => {
  await mockApi(page);
  let fail = true;
  await page.route("**/puzzles/**/level-*.jpg*", (route) => fail ? route.abort() : route.fallback());
  await openGame(page);
  await expect(page.getByText("The image could not load.")).toBeVisible();
  fail = false;
  await page.getByRole("button", { name: "Retry image" }).click();
  await expect(page.getByText("The image could not load.")).toHaveCount(0);
  await page.getByRole("combobox").fill("zzzzz");
  await expect(page.getByText("No matching people. Try another name.")).toBeVisible();
  await page.getByRole("combobox").press("Escape");
  await expect(page.getByRole("combobox")).toHaveAttribute("aria-expanded", "false");
});

// The matching rules themselves are covered in game.unit.ts.
test("suggestions follow the typed name and hide guessed people", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  const combobox = page.getByRole("combobox", { name: "Your guess" });

  await combobox.fill("albert e");
  await expect(page.getByRole("option", { name: "Albert Einstein" })).toBeVisible();

  await combobox.fill("ank");
  await expect(page.getByRole("option")).toHaveCount(0);

  await guess(page, "Tom Hanks");
  await combobox.fill("t");
  await expect(page.getByRole("option", { name: "Taylor Swift" })).toBeVisible();
  await expect(page.getByRole("option", { name: "Tom Hanks" })).toHaveCount(0);
});

test("a mouse click on a suggestion submits it", async ({ page, isMobile }) => {
  test.skip(isMobile, "Touch taps only fill the input");
  await mockApi(page);
  await openGame(page);
  await page.getByRole("combobox", { name: "Your guess" }).fill("ade");
  await page.getByRole("option", { name: "Adele" }).click();
  await expect(page.getByRole("img", { name: /detail level 2 of/i })).toBeVisible();
  await expect(page.getByRole("combobox", { name: "Your guess" })).toHaveValue("");
});

test("dark mode toggles and persists across reloads", async ({ page }) => {
  await page.emulateMedia({ colorScheme: "light" });
  await mockApi(page);
  await openGame(page);

  const themeToggle = page.getByRole("button", { name: "Switch to dark mode" });
  const iconOffset = await themeToggle.evaluate((button) => {
    const icon = button.querySelector("svg");
    if (!icon) throw new Error("Theme toggle icon is missing");
    const buttonBounds = button.getBoundingClientRect();
    const iconBounds = icon.getBoundingClientRect();
    return Math.max(
      Math.abs(buttonBounds.left + buttonBounds.width / 2 - iconBounds.left - iconBounds.width / 2),
      Math.abs(buttonBounds.top + buttonBounds.height / 2 - iconBounds.top - iconBounds.height / 2),
    );
  });
  expect(iconOffset).toBeLessThan(1);

  await themeToggle.click();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
  await expect(page.locator("body")).toHaveCSS("background-color", "rgb(25, 27, 32)");

  await page.reload();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
  await page.getByRole("button", { name: "Switch to light mode" }).click();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "light");
});

test("follows system theme until a manual choice is saved", async ({ page }) => {
  await page.emulateMedia({ colorScheme: "dark" });
  await mockApi(page);
  await openGame(page);
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");

  await page.emulateMedia({ colorScheme: "light" });
  await expect(page.locator("html")).toHaveAttribute("data-theme", "light");
  await page.getByRole("button", { name: "Switch to dark mode" }).click();
  await page.emulateMedia({ colorScheme: "light" });
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");

  await page.reload();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
});

test("pixelated practice games are unscored and replayable", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  const practiceMenu = page.getByRole("button", { name: "Practice", exact: true });
  const pixelatedPractice = page.getByRole("button", { name: "Pixelated", exact: true });
  const mosaicPractice = page.getByRole("button", { name: "Mosaic", exact: true });
  await expect(pixelatedPractice).toHaveCount(0);
  await practiceMenu.click();
  await expect(practiceMenu).toHaveAttribute("aria-expanded", "true");
  await expect(pixelatedPractice).toHaveAttribute("aria-pressed", "false");
  await expect(mosaicPractice).toHaveAttribute("aria-pressed", "false");
  await pixelatedPractice.click();
  await expect(practiceMenu).toHaveAttribute("aria-expanded", "false");
  await expect(page.getByText("Practice mode (unscored)")).toBeVisible();
  await practiceMenu.click();
  await expect(pixelatedPractice).toHaveAttribute("aria-pressed", "true");
  await expect(mosaicPractice).toHaveAttribute("aria-pressed", "false");
  await expect(pixelatedPractice).not.toHaveCSS("background-color", await mosaicPractice.evaluate((button) => getComputedStyle(button).backgroundColor));
  await page.keyboard.press("Escape");
  await expect(pixelatedPractice).toHaveCount(0);
  await expect(practiceMenu).toBeFocused();
  await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
  await page.getByRole("button", { name: "Skip" }).click();
  await expect(page.getByText("Skipped", { exact: true })).toBeVisible();
  await expect(page.getByRole("img", { name: /detail level 2 of/i })).toBeVisible();
  await guess(page, "Tom Hanks");
  await expect(page.getByRole("heading", { name: "Meet this face." })).toBeVisible();
  await expect(page.locator(".result .score")).toHaveCount(0);
  await page.getByRole("button", { name: "Play next" }).click();
  await expect(page.getByText("Practice mode (unscored)")).toBeVisible();
  await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
  await practiceMenu.click();
  await expect(pixelatedPractice).toHaveAttribute("aria-pressed", "true");
});

test("a level picked after one game does not carry over to the next", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  await guess(page, "Albert Einstein");
  await page.getByRole("button", { name: "Show detail level 1" }).click();
  await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
  await startPractice(page, "Pixelated");
  await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
  await guess(page, "Tom Hanks");
  await expect(page.getByRole("img", { name: /original portrait/i })).toBeVisible();
  await expect(page.getByRole("button", { name: "THE BIG PICTURE" })).toHaveAttribute("aria-pressed", "true");
});

test("mosaic practice can be started", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  const practiceMenu = page.getByRole("button", { name: "Practice", exact: true });
  const pixelatedPractice = page.getByRole("button", { name: "Pixelated", exact: true });
  const mosaicPractice = page.getByRole("button", { name: "Mosaic", exact: true });
  await practiceMenu.click();
  await page.getByRole("heading", { name: "Guess the famous person." }).click();
  await expect(mosaicPractice).toHaveCount(0);
  await startPractice(page, "Mosaic");
  await expect(page.getByText("Practice mode (unscored)")).toBeVisible();
  await practiceMenu.click();
  await expect(mosaicPractice).toHaveAttribute("aria-pressed", "true");
  await expect(pixelatedPractice).toHaveAttribute("aria-pressed", "false");
  await expect(page.getByText("PRACTICE / UNSCORED")).toBeVisible();
  await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
});

test("signing in drops a guess saved for the anonymous player", async ({ page }) => {
  await mockApi(page, { commitAndDrop: true });
  await openGame(page);
  const signIn = page.getByRole("link", { name: "Sign in" });
  await expect(signIn).toHaveAttribute("href", "/api/sign-in/google");
  await guess(page, "Adele");
  await expect(page.getByRole("alert").filter({ hasText: "Connection interrupted" })).toBeVisible();
  await signIn.click();
  await expect(page.getByRole("button", { name: "Sleepy Otter" })).toBeVisible();
  await expect(page.getByRole("img", { name: /detail level 2 of/i })).toBeVisible();
  await expect(page.getByRole("button", { name: "Make a guess" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Retry pending guess" })).toHaveCount(0);
});

test("a signed-in player sees their username and can sign out", async ({ page }) => {
  const api = await mockApi(page, { username: "Sleepy Otter" });
  await openGame(page);
  const playerMenu = page.getByRole("button", { name: "Sleepy Otter" });
  await expect(playerMenu).toHaveText("");
  const masthead = await page.locator(".masthead").boundingBox();
  const account = await playerMenu.boundingBox();
  expect(masthead && account && Math.abs(masthead.x + masthead.width - (account.x + account.width)) < 1).toBe(true);
  await expect(page.getByRole("link", { name: "Sign in" })).toHaveCount(0);
  await playerMenu.click();
  await expect(playerMenu).toHaveAttribute("aria-expanded", "true");
  await expect(page.getByText("Hi Sleepy Otter")).toBeVisible();
  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page.getByRole("link", { name: "Sign in" })).toHaveAttribute("href", "/api/sign-in/google");
  await expect(playerMenu).toHaveCount(0);
  expect(api.signOuts()).toBe(1);
});

test("a signed-in player deletes their account only after confirming", async ({ page }) => {
  await page.clock.install();
  const api = await mockApi(page, { username: "Sleepy Otter" });
  await openGame(page);
  const playerMenu = page.getByRole("button", { name: "Sleepy Otter" });
  await playerMenu.click();
  await expect(page.locator("#player-menu-list button")).toHaveText(["Change username", "Delete account", "Sign out"]);
  await page.getByRole("button", { name: "Delete account" }).click();
  await expect(page.getByText("Delete Sleepy Otter with all its games and daily record?")).toBeVisible();
  await expect(page.getByRole("button", { name: "Cancel" })).toBeFocused();
  await page.getByRole("button", { name: "Cancel" }).click();
  await expect(playerMenu).toHaveAttribute("aria-expanded", "false");
  expect(api.deletes()).toBe(0);
  await playerMenu.click();
  await page.getByRole("button", { name: "Delete account" }).click();
  const deleteButton = page.locator(".delete-panel .danger");
  await expect(deleteButton).toHaveText("Delete (5)");
  await expect(deleteButton).toBeDisabled();
  await page.clock.runFor(4000);
  await expect(deleteButton).toHaveText("Delete (1)");
  await expect(deleteButton).toBeDisabled();
  await page.clock.runFor(1000);
  await expect(deleteButton).toHaveText("Delete");
  await deleteButton.click();
  await expect(page.getByRole("link", { name: "Sign in" })).toHaveAttribute("href", "/api/sign-in/google");
  await expect(playerMenu).toHaveCount(0);
  expect(api.deletes()).toBe(1);
});

test("the footer links to the about page with the privacy policy", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  await expect(page.getByRole("contentinfo").getByRole("link", { name: "Pixle on GitHub" })).toBeVisible();
  await page.getByRole("link", { name: "About Pixle" }).click();
  await expect(page).toHaveURL((url) => url.pathname === "/about");
  await expect(page.getByRole("heading", { name: "Privacy" })).toBeInViewport();
  await expect(page.getByText("choose Delete account")).toBeVisible();
});

test("a failed sign-in is explained and its code leaves the address", async ({ page }) => {
  await mockApi(page);
  await openGame(page, "/?sign_in_error=sign_in_failed");
  await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
  await expect(page.locator(".error-box[role='alert']")).toContainText("Signing in with Google did not work");
  await expect(page).toHaveURL((url) => url.pathname === "/" && url.search === "");
});

test("a signed-in player changes their username from the menu", async ({ page }) => {
  await mockApi(page, { username: "Sleepy Otter" });
  await openGame(page);
  await page.getByRole("button", { name: "Sleepy Otter" }).click();
  await page.getByRole("button", { name: "Change username" }).click();
  const field = page.getByRole("textbox", { name: "Username" });
  await expect(field).toHaveValue("Sleepy Otter");
  await expect(field).toBeFocused();
  await field.fill("  Quiet   Comet ");
  await page.getByRole("button", { name: "Save" }).click();
  const playerMenu = page.getByRole("button", { name: "Quiet Comet" });
  await expect(playerMenu).toBeFocused();
  await expect(playerMenu).toHaveAttribute("aria-expanded", "false");
  await expect(field).toHaveCount(0);
});

test("a puzzle that loads late focuses the guess field but not over an open rename form", async ({ page, isMobile }) => {
  test.skip(isMobile, "The guess field takes focus only where a keyboard is likely.");
  await mockApi(page, { username: "Sleepy Otter" });
  await openGame(page);
  const guessField = page.getByRole("combobox", { name: "Your guess" });
  await expect(guessField).toBeFocused();
  let sendPuzzle = () => {};
  const held = new Promise<void>((resolve) => { sendPuzzle = resolve; });
  await page.route("**/api/puzzles/daily", async (route) => {
    await held;
    await route.fallback();
  });
  await page.reload();
  await page.getByRole("button", { name: "Account: Sleepy Otter" }).click();
  await page.getByRole("button", { name: "Change username" }).click();
  const field = page.getByRole("textbox", { name: "Username" });
  await expect(field).toBeFocused();
  sendPuzzle();
  await expect(guessField).toBeVisible();
  // The guess field takes focus in the frame after it appears.
  await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))));
  await expect(field).toBeFocused();
});

test("a refused username is explained and the form stays open", async ({ page }) => {
  await mockApi(page, { username: "Sleepy Otter" });
  await openGame(page);
  const playerMenu = page.getByRole("button", { name: "Sleepy Otter" });
  await playerMenu.click();
  await page.getByRole("button", { name: "Change username" }).click();
  const field = page.getByRole("textbox", { name: "Username" });
  const refusal = page.locator(".rename-form [role='alert']");
  await field.fill("ab");
  await field.press("Enter");
  await expect(refusal).toContainText("Use 3 to 20 letters or digits");
  await field.fill("Admin");
  await field.press("Enter");
  await expect(refusal).toContainText("This username is not allowed");
  await field.fill(takenUsername.toLowerCase());
  await page.getByRole("button", { name: "Save" }).click();
  await expect(refusal).toContainText("Another player already has this username");
  await expect(field).toHaveValue(takenUsername.toLowerCase());
  await page.getByRole("button", { name: "Cancel" }).click();
  await expect(field).toHaveCount(0);
  await expect(playerMenu).toBeFocused();
});

test("after a first sign-in the menu shows the new username and offers to change it", async ({ page }) => {
  await mockApi(page, { username: "Sleepy Otter" });
  await openGame(page);
  await page.goto("/?signed_in=new");
  await expect(page.getByText("You're Sleepy Otter.")).toBeVisible();
  await expect(page).toHaveURL((url) => url.pathname === "/" && url.search === "");
  await page.getByRole("button", { name: "Change it?" }).click();
  await expect(page.getByRole("textbox", { name: "Username" })).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(page.getByRole("textbox", { name: "Username" })).toHaveCount(0);
  await page.reload();
  await expect(page.getByRole("button", { name: "Sleepy Otter" })).toHaveAttribute("aria-expanded", "false");
  await expect(page.getByText("You're Sleepy Otter.")).toHaveCount(0);
});

test("a long username and its rename form fit a narrow screen", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 });
  await mockApi(page, { username: "W".repeat(20) });
  await openGame(page);
  const fitsWidth = () => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth);
  await expect(page.getByRole("button", { name: "Practice", exact: true })).toBeVisible();
  expect(await fitsWidth()).toBe(true);
  const logo = await page.locator(".brand-logo").boundingBox();
  const practice = await page.getByRole("button", { name: "Practice", exact: true }).boundingBox();
  expect(logo && practice && logo.x + logo.width <= practice.x).toBe(true);
  await page.getByRole("button", { name: "W".repeat(20) }).click();
  const menu = await page.locator(".player-panel").boundingBox();
  expect(menu && menu.x >= 0 && menu.x + menu.width <= 360).toBe(true);
  await page.getByRole("button", { name: "Change username" }).click();
  const form = await page.locator(".rename-form").boundingBox();
  expect(form && form.x >= 0 && form.x + form.width <= 360).toBe(true);
  expect(await fitsWidth()).toBe(true);
  await page.getByRole("button", { name: "Cancel" }).click();
  await page.getByRole("button", { name: "W".repeat(20) }).click();
  await page.getByRole("button", { name: "Delete account" }).click();
  const question = await page.locator(".delete-panel").boundingBox();
  expect(question && question.x >= 0 && question.x + question.width <= 360).toBe(true);
  expect(await fitsWidth()).toBe(true);
});

function boardRowOf(page: Page, username: string) {
  return page.getByRole("row").filter({ has: page.getByText(username, { exact: true }) });
}

test("an anonymous player sees the leaderboard, and its sign-in link drops a saved guess", async ({ page }) => {
  await mockApi(page, { commitAndDrop: true, leaderboard: { rows: [
    { rank: 1, username: "Quiet Comet", played: 3, won: 2, total_score: 1000, win_streak: 2 },
    { ...boardRow(2, "Calm Heron"), win_streak: 0 },
  ], own_rank: null } });
  await openGame(page);
  await guess(page, "Adele");
  await expect(page.getByRole("alert").filter({ hasText: "Connection interrupted" })).toBeVisible();
  await page.goto("/leaderboard");
  await expect(page.getByRole("heading", { name: "Leaderboard" })).toBeVisible();
  for (const name of ["Games played", "Win Rate", "Avg. points per game"]) {
    await expect(page.getByRole("columnheader", { name, exact: true, includeHidden: true })).toHaveAttribute("title", name);
  }
  // 2 of 3 games won is a 67% win rate; 1000 points over 3 games are 333 on average.
  await expect(boardRowOf(page, "Quiet Comet").getByRole("cell", { includeHidden: true }))
    .toHaveText(["1", "Quiet Comet · 2", "1000", "3", "67%", "333"]);
  await expect(boardRowOf(page, "Quiet Comet").getByRole("img", { name: "Win streak: 2" })).toBeVisible();
  await expect(boardRowOf(page, "Calm Heron").getByRole("img")).toHaveCount(0);
  await expect(page.locator("tr[aria-current]")).toHaveCount(0);
  await expect(page.getByText("Signed-in players ranked by their total score from daily puzzles.")).toHaveCount(0);
  await page.getByRole("main").getByRole("link", { name: "Sign in" }).click();
  await expect(page.getByRole("button", { name: "Sleepy Otter" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Make a guess" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Retry pending guess" })).toHaveCount(0);
});

test("a signed-in player's own row is highlighted", async ({ page }) => {
  await mockApi(page, { username: "Sleepy Otter", leaderboard: {
    rows: [boardRow(1, "Calm Heron"), boardRow(2, "Sleepy Otter"), boardRow(3, "Brave Finch")], own_rank: 2,
  } });
  await openGame(page, "/leaderboard");
  await expect(page.getByText("Signed-in players ranked by their total score from daily puzzles.")).toBeVisible();
  const own = boardRowOf(page, "Sleepy Otter");
  await expect(own).toHaveAttribute("aria-current", "true");
  await expect(page.locator("tr[aria-current]")).toHaveCount(1);
  const background = (username: string) => boardRowOf(page, username).getByRole("cell").first()
    .evaluate((cell) => getComputedStyle(cell).backgroundColor);
  expect(await background("Sleepy Otter")).not.toBe(await background("Calm Heron"));
  await expect(page.getByRole("link", { name: "Sign in" })).toHaveCount(0);
  await expect(page.getByText("Play a daily puzzle to get ranked.")).toHaveCount(0);
});

test("an own row below the top 50 follows a gap", async ({ page }) => {
  const top = Array.from({ length: 50 }, (_, index) => boardRow(index + 1, `Player ${index + 1}`));
  await mockApi(page, { username: "Sleepy Otter", leaderboard: { rows: [...top, boardRow(73, "Sleepy Otter")], own_rank: 73 } });
  await openGame(page, "/leaderboard");
  const rows = page.getByRole("row");
  await expect(rows).toHaveCount(1 + 50 + 1 + 1);
  await expect(rows.nth(50)).toContainText("Player 50");
  await expect(rows.nth(51)).toHaveText("…");
  await expect(rows.nth(52)).toHaveAttribute("aria-current", "true");
  await expect(rows.nth(52).getByRole("cell").first()).toHaveText("73");
});

test("a signed-in player without a finished daily game is told how to get ranked", async ({ page }) => {
  await mockApi(page, { username: "Sleepy Otter", leaderboard: { rows: [boardRow(1, "Calm Heron")], own_rank: null } });
  await openGame(page, "/leaderboard");
  await expect(page.getByText("Play a daily puzzle to get ranked.")).toBeVisible();
  await expect(boardRowOf(page, "Calm Heron")).toBeVisible();
  await expect(page.locator("tr[aria-current]")).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Sign in" })).toHaveCount(0);
});

for (const path of ["/leaderboard", "/about"]) {
  test(`a signed-in player can sign out on ${path}`, async ({ page }) => {
    const api = await mockApi(page, { username: "Sleepy Otter" });
    await openGame(page, path);
    await page.getByRole("button", { name: "Account: Sleepy Otter" }).click();
    await page.getByRole("button", { name: "Sign out" }).click();
    await expect(page.getByRole("banner").getByRole("link", { name: "Sign in" })).toBeVisible();
    await expect(page).toHaveURL((url) => url.pathname === path);
    expect(api.signOuts()).toBe(1);
  });

  test(`a failed session is explained on ${path}`, async ({ page }) => {
    await mockApi(page);
    await page.route("**/api/session", (route) => route.fulfill({ status: 503, json: { detail: "Unavailable" } }));
    await openGame(page, path);
    await expect(page.locator(".error-box[role='alert']")).toBeVisible();
    await expect(page.getByText("Loading the leaderboard...")).toHaveCount(0);
  });
}

for (const { path, name } of [
  { path: "/leaderboard", name: "Pixelated" },
  { path: "/about", name: "Mosaic" },
] as const) {
  test(`${name} practice picked on ${path} starts on the game page once`, async ({ page }) => {
    await mockApi(page);
    await openGame(page, path);
    await startPractice(page, name);
    await expect(page.getByText("Practice mode (unscored)")).toBeVisible();
    await expect(page).toHaveURL((url) => url.pathname === "/" && url.search === "");
    await page.getByRole("button", { name: "Practice", exact: true }).click();
    await expect(page.getByRole("button", { name, exact: true })).toHaveAttribute("aria-pressed", "true");
    await page.reload();
    await expect(page.getByText("DAILY / UTC")).toBeVisible();
    await expect(page.getByText("Practice mode (unscored)")).toHaveCount(0);
    await page.goBack();
    await expect(page).toHaveURL((url) => url.pathname === path);
  });
}

test("the leaderboard starts one browser session and shows a changed username", async ({ page }) => {
  const own = boardRow(1, "Sleepy Otter");
  await mockApi(page, { username: "Sleepy Otter", leaderboard: { rows: [own], own_rank: 1 } });
  let sessions = 0;
  page.on("request", (request) => { if (new URL(request.url()).pathname === "/api/session") sessions += 1; });
  await openGame(page, "/leaderboard");
  await expect(boardRowOf(page, "Sleepy Otter")).toBeVisible();
  expect(sessions).toBe(1);
  await page.getByRole("button", { name: "Account: Sleepy Otter" }).click();
  await page.getByRole("button", { name: "Change username" }).click();
  await page.getByRole("textbox", { name: "Username" }).fill("Quiet Comet");
  own.username = "Quiet Comet";
  await page.getByRole("button", { name: "Save" }).click();
  await expect(boardRowOf(page, "Quiet Comet")).toHaveAttribute("aria-current", "true");
});

/** Where the header's logo and the footer sit in the window. */
function framePosition(page: Page) {
  return page.evaluate(() => {
    const logo = document.querySelector(".brand-logo")!.getBoundingClientRect();
    const footer = document.querySelector("footer")!.getBoundingClientRect();
    return { logoLeft: logo.left, logoTop: logo.top, footerTop: footer.top, footerBottom: footer.bottom };
  });
}

const longBoard: MockLeaderboard = {
  rows: Array.from({ length: 50 }, (_, index) => boardRow(index + 1, `Player ${index + 1}`)), own_rank: null,
};

test("the header and footer sit where the game page has them on every page", async ({ page, isMobile }) => {
  test.skip(isMobile, "Small windows scroll the whole page.");
  await mockApi(page, { leaderboard: longBoard });
  await openGame(page);
  for (const width of [800, 1280]) {
    await page.setViewportSize({ width, height: 1000 });
    await page.goto("/");
    await expect(page.getByRole("img", { name: /detail level 1 of/i })).toBeVisible();
    const game = await framePosition(page);
    for (const path of ["/leaderboard", "/about"]) {
      await page.goto(path);
      await expect(path === "/about" ? page.getByRole("heading", { name: "Imprint" }) : page.getByRole("table")).toBeAttached();
      const other = await framePosition(page);
      for (const key of ["logoLeft", "logoTop", "footerTop", "footerBottom"] as const) {
        expect(Math.abs(other[key] - game[key]), `${key} on ${path} at ${width}px`).toBeLessThanOrEqual(1);
      }
    }
  }
});

test("in a short window only the player rows scroll", async ({ page, isMobile }) => {
  test.skip(isMobile, "Small windows scroll the whole page.");
  await page.setViewportSize({ width: 1280, height: 700 });
  await mockApi(page, { leaderboard: longBoard });
  await openGame(page, "/leaderboard");
  await expect(page.getByRole("contentinfo")).toBeInViewport({ ratio: 0.95 });
  await expect(boardRowOf(page, "Player 50")).not.toBeInViewport();
  await boardRowOf(page, "Player 1").hover();
  await page.mouse.wheel(0, 5000);
  await expect(boardRowOf(page, "Player 50")).toBeInViewport({ ratio: 0.95 });
  await expect(page.getByRole("heading", { name: "Leaderboard" })).toBeInViewport({ ratio: 0.95 });
  await expect(page.getByRole("columnheader", { name: "Points", exact: true })).toBeInViewport({ ratio: 0.95 });
  await expect(page.getByRole("contentinfo")).toBeInViewport({ ratio: 0.95 });
  expect(await page.evaluate(() => window.scrollY)).toBe(0);
});

test("on a phone short pages fill the screen and long ones scroll as a whole", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await mockApi(page);
  await openGame(page, "/leaderboard");
  await expect(page.getByText("No one is on the leaderboard yet.")).toBeVisible();
  expect(Math.abs((await framePosition(page)).footerBottom - 844)).toBeLessThanOrEqual(1);
  await page.goto("/about");
  await expect(page.getByRole("heading", { name: "Imprint" })).toBeAttached();
  await expect(page.getByRole("contentinfo")).not.toBeInViewport();
  await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight));
  await expect(page.getByRole("contentinfo")).toBeInViewport({ ratio: 0.95 });
});

test("the leaderboard icon at the top opens the leaderboard", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  await page.getByRole("link", { name: "Leaderboard" }).click();
  await expect(page).toHaveURL((url) => url.pathname === "/leaderboard");
  await expect(page.getByRole("heading", { name: "Leaderboard" })).toBeVisible();
});

test("the leaderboard says when no one is on it yet", async ({ page }) => {
  await mockApi(page);
  await openGame(page, "/leaderboard");
  await expect(page.getByRole("heading", { name: "Leaderboard" })).toBeVisible();
  await expect(page.getByText("No one is on the leaderboard yet.")).toBeVisible();
  await expect(page.getByRole("table")).toHaveCount(0);
});

test("the leaderboard fits a narrow screen with a long username", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 });
  const username = "W".repeat(20);
  await mockApi(page, { username, leaderboard: { rows: [boardRow(1, username), boardRow(2, "Calm Heron")], own_rank: 1 } });
  await openGame(page, "/leaderboard");
  const cell = page.getByRole("cell").filter({ hasText: username });
  await expect(cell).toBeVisible();
  expect(await cell.evaluate((element) => element.scrollWidth <= element.clientWidth)).toBe(true);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
