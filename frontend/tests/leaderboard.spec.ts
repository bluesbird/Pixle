import { expect, test } from "@playwright/test";
import { boardRow, boardRowOf, guess, mockApi, openGame } from "./mockApi";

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
