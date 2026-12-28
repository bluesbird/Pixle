import { expect, test, type Page } from "@playwright/test";
import { boardRow, boardRowOf, mockApi, openGame, type MockLeaderboard } from "./mockApi";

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

test("the footer links to the about page with the privacy policy", async ({ page }) => {
  await mockApi(page);
  await openGame(page);
  await expect(page.getByRole("contentinfo").getByRole("link", { name: "Pixle on GitHub" })).toBeVisible();
  await page.getByRole("link", { name: "About & Privacy" }).click();
  await expect(page).toHaveURL((url) => url.pathname === "/about");
  await expect(page.getByRole("heading", { name: "Privacy" })).toBeInViewport();
  await expect(page.getByText("choose Delete account")).toBeVisible();
});

test("how to play waits for the first page other than the about page", async ({ page }) => {
  await mockApi(page);
  await page.goto("/about");
  await expect(page.getByRole("heading", { name: "Privacy" })).toBeVisible();
  await expect(page.getByRole("dialog")).toHaveCount(0);

  await page.goto("/");
  await expect(page.getByRole("dialog", { name: "How to play" })).toBeVisible();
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

test("the link for Google Play opens the part about deleting an account", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 500 });
  await mockApi(page);
  await page.goto("/about#delete-account");
  await expect(page.getByRole("heading", { name: "Delete your account" })).toBeInViewport();
  await expect(page.getByRole("heading", { name: "About Pixle" })).not.toBeInViewport();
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
