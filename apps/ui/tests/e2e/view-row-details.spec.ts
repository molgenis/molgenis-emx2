import { test, expect } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import { signin } from "./testUtils/testUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

test.describe("entity details page", () => {
  test("it should be possible to view row details", async ({ page }) => {
    await page.goto(`${route}pet%20store/Pet`);
    await page.getByRole("button", { name: "View details for spike" }).click();
    await expect(
      page.locator("div").filter({ hasText: "spike" }).nth(4)
    ).toBeVisible();
    await expect(page.getByText("name").first()).toBeVisible();
    await expect(
      page.locator("span").filter({ hasText: "spike" })
    ).toBeVisible();
    await expect(page.getByText("status").first()).toBeVisible();
    await expect(page.getByText("sold")).toBeVisible();
    await expect(page.getByText("weight")).toBeVisible();
    await expect(
      page.getByRole("definition").filter({ hasText: "15.7" })
    ).toBeVisible();
  });

  test("an editor finds view details as the first row action", async ({
    page,
  }) => {
    await page.goto(`${route}pet%20store/Pet`);
    await signin(page, "admin", "admin");
    await page.getByRole("button", { name: "Row actions for spike" }).click();
    const menuItems = page
      .getByRole("list", { name: "Row actions for spike" })
      .getByRole("button");
    await expect(menuItems).toHaveText([
      "View details",
      "Edit",
      "Copy",
      "Delete",
    ]);

    await menuItems.first().click();
    await expect(page).toHaveURL(/[?&]keys=/);
    await expect(
      page.getByRole("definition").filter({ hasText: "15.7" })
    ).toBeVisible();
  });
});
