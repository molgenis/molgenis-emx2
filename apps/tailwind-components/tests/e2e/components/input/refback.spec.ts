import { test, expect } from "@playwright/test";
import playwrightConfig from "../../../../playwright.config";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/tailwind-components/#/";

test.beforeEach(async ({ page }) => {
  await page.goto(`${route}input/RefBack.story`);
});

test("should show the draft label on a refback item with mg_draft set to true", async ({
  page,
}) => {
  const draftItemToggle = page
    .getByRole("listitem")
    .filter({ hasText: "ORDER:7ztyXho2Qi" })
    .first()
    .locator('button[id$="-toggle"]');

  await expect(
    draftItemToggle.getByText("Draft", { exact: true })
  ).toBeVisible();
});

test("should not show the draft label on a refback item without mg_draft", async ({
  page,
}) => {
  const itemToggle = page
    .getByRole("listitem")
    .filter({ hasText: "ORDER:6fe7a528-2e97-48cc-91e6-a94c689b4919" })
    .first()
    .locator('button[id$="-toggle"]');

  await expect(itemToggle).toBeVisible();
  await expect(itemToggle.getByText("Draft", { exact: true })).toHaveCount(0);
});
