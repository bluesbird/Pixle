import { expect, test } from "@playwright/test";

test("live API completes a puzzle and restores it after reload", async ({ page }, testInfo) => {
  test.skip(process.env.PIXLE_LIVE_API !== "true", "Start a configured API and set PIXLE_LIVE_API=true");
  await page.goto("/");
  await page.getByRole("button", { name: "Got it", exact: true }).click();
  await expect(page.getByRole("combobox")).toBeEnabled();
  await expect(page.getByRole("img")).toBeVisible();
  await expect(page.getByText("Loading image...", { exact: true })).toHaveCount(0);
  await page.screenshot({ path: testInfo.outputPath("initial.png"), fullPage: true });
  await page.getByRole("combobox").fill("Tay");
  await page.getByRole("option", { name: "Taylor Swift" }).click();
  await expect(page.getByRole("img", { name: /detail level 2 of/i })).toBeVisible();
  await page.reload();
  await expect(page.getByText("Taylor Swift", { exact: true })).toBeVisible();
  await page.getByRole("combobox").fill("Einstein");
  await page.getByRole("option", { name: "Albert Einstein" }).click();
  await expect(page.getByRole("heading", { name: "Meet today's face." })).toBeVisible();
  await expect(page.locator(".result .score")).toHaveText("400");
  await page.reload();
  await expect(page.getByRole("heading", { name: "Meet today's face." })).toBeVisible();
  await expect(page.getByRole("region", { name: "Your daily record" }).getByText("400")).toBeVisible();
  await page.screenshot({ path: testInfo.outputPath("result.png"), fullPage: true });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test("live API plays practice games with their images", async ({ page }) => {
  test.skip(process.env.PIXLE_LIVE_API !== "true", "Start a configured API and set PIXLE_LIVE_API=true");
  const imageLoaded = async (name: RegExp) => {
    await expect(page.getByRole("img", { name })).toBeVisible();
    await expect(page.getByText("Loading image...", { exact: true })).toHaveCount(0);
    await expect(page.getByText("The image could not load.", { exact: true })).toHaveCount(0);
  };
  await page.goto("/");
  await page.getByRole("button", { name: "Got it", exact: true }).click();
  await page.getByRole("button", { name: "Practice", exact: true }).click();
  await page.getByRole("button", { name: "Pixelated", exact: true }).click();
  await expect(page.getByText("Practice mode (unscored)")).toBeVisible();
  for (let level = 1; level <= 5; level++) {
    await imageLoaded(new RegExp(`detail level ${level} of`, "i"));
    await page.getByRole("button", { name: "Skip" }).click();
  }
  await expect(page.getByRole("heading", { name: "Meet this face." })).toBeVisible();
  await imageLoaded(/original portrait/i);
  await page.getByRole("button", { name: "Practice", exact: true }).click();
  await page.getByRole("button", { name: "Mosaic", exact: true }).click();
  await imageLoaded(/detail level 1 of/i);
  await page.getByRole("button", { name: "Practice", exact: true }).click();
  await expect(page.getByRole("button", { name: "Mosaic", exact: true })).toHaveAttribute("aria-pressed", "true");
});
