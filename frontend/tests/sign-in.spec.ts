import { expect, test } from "@playwright/test";
import { guess, mockApi, openGame, takenUsername } from "./mockApi";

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
  await expect(page.getByText("Hi, Sleepy Otter!")).toBeVisible();
  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page.getByRole("link", { name: "Sign in" })).toHaveAttribute("href", "/api/sign-in/google");
  await expect(playerMenu).toHaveCount(0);
  expect(api.signOuts()).toBe(1);
});

test("the account menu closes on Escape or a click outside", async ({ page }) => {
  await mockApi(page, { username: "Sleepy Otter" });
  await openGame(page);
  const playerMenu = page.getByRole("button", { name: "Sleepy Otter" });
  await playerMenu.click();
  await page.keyboard.press("Tab");
  await expect(page.getByRole("button", { name: "Change username" })).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(page.getByRole("button", { name: "Change username" })).toHaveCount(0);
  await expect(playerMenu).toBeFocused();
  await playerMenu.click();
  await expect(page.getByRole("button", { name: "Change username" })).toBeVisible();
  await page.getByRole("heading", { name: "Guess the famous person." }).click();
  await expect(page.getByRole("button", { name: "Change username" })).toHaveCount(0);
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
