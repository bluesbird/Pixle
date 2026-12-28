import { expect, test, type Page } from "@playwright/test";
import { guess, mockApi, openGame, puzzleId, startPractice } from "./mockApi";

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

for (const { path, name } of [
  { path: "/leaderboard", name: "Pixelated" },
  { path: "/about", name: "Mosaic" },
] as const) {
  test(`${name} practice picked on ${path} starts on the game page once`, async ({ page }) => {
    await mockApi(page);
    await openGame(page); // Closes "How to play", which would open after /about.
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
