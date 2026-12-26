import { test, expect, type Page } from "@playwright/test";
import playwrightConfig from "../../playwright.config";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

async function markDocument(page: Page) {
  await page.evaluate(() => {
    (window as any).__sameDocument = true;
  });
}

async function expectSameDocument(page: Page) {
  expect(await page.evaluate(() => (window as any).__sameDocument)).toBe(true);
}

test.describe("browser back button", () => {
  test("goes back from a table to the schema page without reloading", async ({
    page,
  }) => {
    await page.goto(`${route}pet%20store`);
    await page.getByRole("link", { name: "Pet", exact: true }).click();
    await expect(page).toHaveURL(/\/pet%20store\/Pet$/);
    await expect(page.getByRole("heading", { name: "Pet" })).toBeVisible();
    await markDocument(page);

    await page.goBack();

    await expect(page).toHaveURL(/\/pet%20store$/);
    await expect(
      page.getByRole("heading", { name: /Tables in/ })
    ).toBeVisible();
    await expectSameDocument(page);
  });

  test("goes back to the previous page of a table without reloading", async ({
    page,
  }) => {
    await page.goto(`${route}catalogue-demo/Resources?_pagesize=10`);
    const pageInput = page.getByLabel("go to specific page");
    await expect(pageInput).toHaveValue("1", { timeout: 30000 });
    const headers = await page
      .locator("thead")
      .last()
      .locator("th")
      .allTextContents();
    const idColumn = headers.findIndex(
      (header) => header.trim().toLowerCase() === "id"
    );
    expect(idColumn).toBeGreaterThan(0);
    const firstRowId = page
      .locator("tbody tr")
      .first()
      .locator("td")
      .nth(idColumn);
    await expect(firstRowId).toBeVisible();
    const firstPageRowId = await firstRowId.textContent();
    await markDocument(page);

    await page.getByRole("link", { name: "Go to page 2" }).click();
    await expect(page).toHaveURL(/[?&]_page=2/);
    await expect(pageInput).toHaveValue("2");
    await expect(firstRowId).not.toHaveText(firstPageRowId!);

    await page.goBack();

    await expect(page).not.toHaveURL(/[?&]_page=2/);
    await expect(pageInput).toHaveValue("1");
    await expect(firstRowId).toHaveText(firstPageRowId!);
    await expectSameDocument(page);
  });
});
