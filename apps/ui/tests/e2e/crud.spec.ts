import { test, expect } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import { clickRowMenuAction } from "./testUtils/testUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

test.beforeEach(async ({ page }) => {
  await page.goto(`${route}pet%20store/Pet`);
  if (await page.getByRole("button", { name: "Signin" })) {
    await page.getByRole("button", { name: "Signin" }).click();
    await page.getByRole("textbox", { name: "Username" }).click();
    await page.getByRole("textbox", { name: "Username" }).fill("admin");
    await page.getByRole("textbox", { name: "Username" }).press("Tab");
    await page.getByRole("textbox", { name: "Password" }).fill("admin");
    await page.getByRole("button", { name: "Sign in" }).click();
  }

  await expect(page.getByRole("button", { name: "Account" })).toBeVisible();
});

test.afterEach(async ({ page }) => {
  const targetCell = await page.getByRole("cell", { name: "e2e", exact: true });
  await expect(targetCell).toBeVisible();
  await page.getByRole("searchbox", { name: "Search Pet" }).click();
  await page.getByRole("searchbox", { name: "Search Pet" }).fill("e2e");
  await expect(page.getByRole("row")).toHaveCount(2);
  await clickRowMenuAction(page, page.getByRole("row").nth(1), "Delete");
  await page.getByRole("button", { name: "Delete", exact: true }).click();
});

test("add new row", async ({ page }) => {
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");

  await page.getByRole("button", { name: "Add", exact: true }).click();
  await page.getByRole("textbox", { name: "name Required" }).click();
  await page.getByRole("textbox", { name: "name Required" }).fill("e2e");
  await page
    .locator('[id="pet store-Pet-category-form-field-input-radio-group"]')
    .getByText("cat", { exact: true })
    .click();

  // work around for scroll to next required field
  await page.getByRole("link", { name: "Heading2" }).click();

  await page.getByRole("textbox", { name: "weight Required" }).click();
  await page.getByRole("textbox", { name: "weight Required" }).fill("23");
  await page.getByRole("button", { name: "Save", exact: true }).click();
  // wait for the insert to finish, closing the modal earlier skips the table refresh
  await expect(page.getByText("inserted Pet")).toBeVisible();
  await page.getByRole("button", { name: "Close modal", exact: true }).click();

  await expect(
    page.getByRole("cell", { name: "e2e", exact: true })
  ).toBeVisible();
});
