import { expect, test } from "@nuxt/test-utils/playwright";
import type { Page } from "@playwright/test";

test.beforeEach(async ({ context, baseURL }) => {
  await context.addCookies([
    {
      name: "mg_allow_analytics",
      value: "false",
      domain: new URL(baseURL as string).hostname,
      path: "/",
    },
  ]);
});

async function markDocument(page: Page) {
  await page.evaluate(() => {
    (window as any).__sameDocument = true;
  });
}

async function expectSameDocument(page: Page) {
  expect(await page.evaluate(() => (window as any).__sameDocument)).toBe(true);
}

test(
  "back button returns to the previous page of the collections list without reloading",
  { tag: "@crossbrowser" },
  async ({ page, goto }) => {
    await goto("/all/collections", { waitUntil: "hydration" });
    const pageInput = page.getByLabel("go to specific page");
    await expect(pageInput).toHaveValue("1");
    const firstResourceName = page.getByRole("main").locator("li h2").first();
    const firstPageName = await firstResourceName.textContent();
    await markDocument(page);

    await page.locator("a").filter({ hasText: "Go to page 2" }).click();
    await expect(page).toHaveURL(/page=2/);
    await expect(pageInput).toHaveValue("2");
    await expect(firstResourceName).not.toHaveText(firstPageName!);

    await page.goBack();

    await expect(page).not.toHaveURL(/page=2/);
    await expect(pageInput).toHaveValue("1");
    await expect(firstResourceName).toHaveText(firstPageName!);
    await expectSameDocument(page);
  }
);

test(
  "back button returns from a collection to the collections list without reloading",
  { tag: "@crossbrowser" },
  async ({ page, goto }) => {
    await goto("/all/collections", { waitUntil: "hydration" });
    const firstResourceLink = page.getByRole("main").locator("li h2 a").first();
    await markDocument(page);

    await firstResourceLink.click();
    await expect(page).toHaveURL(/\/all\/collections\/.+/);

    await page.goBack();

    await expect(page).toHaveURL(/\/all\/collections$/);
    await expect(page.getByLabel("go to specific page")).toHaveValue("1");
    await expectSameDocument(page);
  }
);
