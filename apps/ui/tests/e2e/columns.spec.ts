import { test, expect } from "@playwright/test";
import playwrightConfig from "../../playwright.config";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

test("Can hide and show columns", async ({ page }) => {
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");
  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator('label:has-text("name")').click();
  await page.getByRole("button", { name: "Save" }).click();
  await expect(
    page.getByRole("columnheader", { name: "name" })
  ).not.toBeVisible();
  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator('label:has-text("name")').click();
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("columnheader", { name: "name" })).toBeVisible();
});

test("Select all checkbox supports all, none, and partial column states", async ({
  page,
}) => {
  await page.goto(`${route}pet%20store/Pet`);
  await page.getByRole("button", { name: "Columns" }).click();

  const selectAll = page.getByRole("checkbox", { name: "Select all" });
  await expect(selectAll).toBeChecked();
  expect(
    await selectAll.evaluate(
      (checkbox) => (checkbox as HTMLInputElement).indeterminate
    )
  ).toBe(false);

  await selectAll.click();
  await expect(selectAll).not.toBeChecked();
  expect(
    await selectAll.evaluate(
      (checkbox) => (checkbox as HTMLInputElement).indeterminate
    )
  ).toBe(false);

  await selectAll.click();
  await page.locator('label:has-text("name")').click();
  await expect(selectAll).not.toBeChecked();
  expect(
    await selectAll.evaluate(
      (checkbox) => (checkbox as HTMLInputElement).indeterminate
    )
  ).toBe(true);
});

test("Can change order of columns", async ({ page }) => {
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");

  await expect(page.getByRole("columnheader")).toHaveText([
    "",
    "Draft",
    "name",
    "category",
    "photoUrls",
    "status",
    "tags",
    "weight",
    "orders",
  ]);
  await page.getByRole("button", { name: "Columns" }).click();
  await page
    .locator('label:has-text("name")')
    .dragTo(page.locator('label:has-text("tags")'));
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("columnheader")).toHaveText([
    "",
    "Draft",
    "category",
    "photoUrls",
    "status",
    "tags",
    "name",
    "weight",
    "orders",
  ]);
});

test("Hidden column keeps its place in a custom order when shown again", async ({
  page,
}) => {
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");
  await page.getByRole("button", { name: "Columns" }).click();
  await page
    .locator('label:has-text("name")')
    .dragTo(page.locator('label:has-text("tags")'));
  await page.getByRole("button", { name: "Save" }).click();

  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator('label:has-text("status")').click();
  await page.getByRole("button", { name: "Save" }).click();
  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator('label:has-text("status")').click();
  await page.getByRole("button", { name: "Save" }).click();

  await expect(page.getByRole("columnheader")).toHaveText([
    "",
    "Draft",
    "category",
    "photoUrls",
    "status",
    "tags",
    "name",
    "weight",
    "orders",
  ]);
});

test("Custom order is kept when hiding a column after a reload", async ({
  page,
}) => {
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");
  await page.getByRole("button", { name: "Columns" }).click();
  await page
    .locator('label:has-text("name")')
    .dragTo(page.locator('label:has-text("tags")'));
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page).toHaveURL(/columns=category/);

  await page.reload();
  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator('label:has-text("photoUrls")').click();
  await page.getByRole("button", { name: "Save" }).click();

  await expect(page.getByRole("columnheader")).toHaveText([
    "",
    "Draft",
    "category",
    "status",
    "tags",
    "name",
    "weight",
    "orders",
  ]);
});

test("Reset to default shows hidden columns in default order", async ({
  page,
}) => {
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");
  await page.getByRole("button", { name: "Columns" }).click();
  await page
    .locator('label:has-text("name")')
    .dragTo(page.locator('label:has-text("tags")'));
  await page.locator('label:has-text("weight")').click();
  await page.getByRole("button", { name: "Save" }).click();

  await page.getByRole("button", { name: "Columns" }).click();
  await page.getByRole("button", { name: "Reset to default" }).click();
  await page.getByRole("button", { name: "Save" }).click();

  await expect(page.getByRole("columnheader")).toHaveText([
    "",
    "Draft",
    "name",
    "category",
    "photoUrls",
    "status",
    "tags",
    "weight",
    "orders",
  ]);
});

test("Sort by Ascending orders columns by label and Cancel discards changes", async ({
  page,
}) => {
  const ascending = [
    "",
    "Draft",
    "category",
    "name",
    "orders",
    "photoUrls",
    "status",
    "tags",
    "weight",
  ];
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");
  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator("#column-sorting-select").selectOption("Ascending");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("columnheader")).toHaveText(ascending);

  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator("#column-sorting-select").selectOption("Descending");
  await page.getByRole("button", { name: "Cancel" }).click();
  await expect(page.getByRole("columnheader")).toHaveText(ascending);

  await page.getByRole("button", { name: "Columns" }).click();
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("columnheader")).toHaveText(ascending);
});

test("Sort by shows the current column order after a reload", async ({
  page,
}) => {
  const sortBy = page.locator("#column-sorting-select");
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");
  await page.getByRole("button", { name: "Columns" }).click();
  await sortBy.selectOption("Descending");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page).toHaveURL(/columns=weight/);

  await page.reload();
  await page.getByRole("button", { name: "Columns" }).click();
  await expect(sortBy).toHaveValue("Descending");
  const descendingUrl = page.url();
  await page
    .locator('label:has-text("name")')
    .dragTo(page.locator('label:has-text("tags")'));
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page).not.toHaveURL(descendingUrl);

  await page.reload();
  await page.getByRole("button", { name: "Columns" }).click();
  await expect(sortBy).toHaveValue("Custom");
});

test("Hidden columns keep their place in Ascending order", async ({ page }) => {
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");
  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator("#column-sorting-select").selectOption("Ascending");
  await page.locator('label:has-text("orders")').click();
  await page.locator('label:has-text("status")').click();
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page).toHaveURL(/columns=category[^&]*-orders/);

  await page.reload();
  await page.getByRole("button", { name: "Columns" }).click();
  await expect(page.locator("#column-sorting-select")).toHaveValue("Ascending");
  await expect(page.getByRole("dialog").locator("label")).toHaveText([
    "(De-)select all",
    "category",
    "name",
    "orders",
    "photoUrls",
    "status",
    "tags",
    "weight",
  ]);
});

test("Choosing Default order keeps hidden columns hidden", async ({ page }) => {
  await page.goto(`${route}pet%20store/Pet`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Pet");
  await page.getByRole("button", { name: "Columns" }).click();
  await page.locator("#column-sorting-select").selectOption("Ascending");
  await page.locator('label:has-text("weight")').click();
  await page.locator("#column-sorting-select").selectOption("Default");
  await page.getByRole("button", { name: "Save" }).click();

  await expect(page.getByRole("columnheader")).toHaveText([
    "",
    "Draft",
    "name",
    "category",
    "photoUrls",
    "status",
    "tags",
    "orders",
  ]);
});
