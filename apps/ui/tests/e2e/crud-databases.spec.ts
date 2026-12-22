import type { APIRequestContext, Page } from "@playwright/test";
import { request as apiRequest, expect, test } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import { deleteSchema, gql, RUN_ID, signinAdmin } from "./e2eUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

const EMPTY_DATABASE = `db crud empty ${RUN_ID}`;
const TEMPLATE_DATABASE = `db crud template ${RUN_ID}`;
const TAKEN_DATABASE = `db crud taken ${RUN_ID}`;

let api: APIRequestContext;

test.beforeAll(async () => {
  api = await apiRequest.newContext();
  await signinAdmin(api, route);
});

test.afterAll(async () => {
  const { _schemas } = await gql(api, `${route}graphql`, "{_schemas{id}}");
  const ids = _schemas.map((schema: { id: string }) => schema.id);
  for (const name of [EMPTY_DATABASE, TEMPLATE_DATABASE, TAKEN_DATABASE]) {
    if (ids.includes(name)) {
      await deleteSchema(api, route, name);
    }
  }
  await api.dispose();
});

async function openAsAdmin(page: Page) {
  await signinAdmin(page.request, route);
  await page.goto(route);
}

async function openCreateModal(page: Page, name: string) {
  await page.getByRole("button", { name: "Create database" }).click();
  await page.locator("#create-database-name-input").fill(name);
}

async function chooseTemplate(page: Page, template: string) {
  await page.locator("#create-database-template-input").click();
  await page
    .locator("#listbox-create-database-template-input-options-search")
    .fill(template);
  await page.getByRole("option", { name: template, exact: true }).click();
}

function clickCreate(page: Page) {
  return page.getByRole("button", { name: "Create", exact: true }).click();
}

function status(page: Page) {
  return page.getByRole("status").filter({ hasText: /database/i });
}

test("create, edit and delete a database", async ({ page }) => {
  await openAsAdmin(page);
  await openCreateModal(page, EMPTY_DATABASE);
  await expect(page.getByText("Include demo data")).toBeHidden();
  await page.locator("#create-database-description-input").fill("first");
  await clickCreate(page);

  await expect(status(page)).toContainText("has been created");
  await expect(
    status(page).getByRole("link", { name: "edit its schema" })
  ).toHaveAttribute("href", /\/schema\/$/);
  const row = page.getByRole("row").filter({ hasText: EMPTY_DATABASE });
  await expect(row).toContainText("first");

  await page
    .getByRole("button", { name: `Edit database: ${EMPTY_DATABASE}` })
    .click();
  const description = page.locator("#edit-database-description-input");
  await expect(description).toHaveValue("first");
  await description.fill("second");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(row).toContainText("second");

  const deleteButton = page.getByRole("button", {
    name: `Delete database: ${EMPTY_DATABASE}`,
  });
  await deleteButton.click();
  await page.getByRole("button", { name: "Cancel" }).click();
  await expect(page.getByRole("dialog")).toBeHidden();
  await expect(row).toBeVisible();

  await deleteButton.click();
  await expect(page.getByRole("dialog")).toContainText(EMPTY_DATABASE);
  await page.getByRole("button", { name: "Delete", exact: true }).click();
  await expect(row).toHaveCount(0);
});

test("create a database from a template with demo data", async ({ page }) => {
  test.setTimeout(120_000);
  await openAsAdmin(page);
  await openCreateModal(page, TEMPLATE_DATABASE);
  await chooseTemplate(page, "PET_STORE");
  await page
    .locator("#create-database-demo-data")
    .getByText("Yes", { exact: true })
    .click();
  await clickCreate(page);

  const progress = page.locator("#create-database-progress");
  await expect(progress).toContainText("PET_STORE");
  await expect(progress).toContainText("has been created", {
    timeout: 100_000,
  });
  await progress.getByRole("button", { name: "Done" }).click();
  await expect(
    page.getByRole("row").filter({ hasText: TEMPLATE_DATABASE })
  ).toBeVisible();

  const data = await gql(
    api,
    `${route}${encodeURIComponent(TEMPLATE_DATABASE)}/graphql`,
    "{Pet_agg{count}}"
  );
  expect(data.Pet_agg.count).toBeGreaterThan(0);
});

test("shows that creating from a template failed", async ({ page }) => {
  await openAsAdmin(page);
  await openCreateModal(page, TAKEN_DATABASE);
  await chooseTemplate(page, "PET_STORE");
  await gql(
    api,
    `${route}graphql`,
    `mutation create($name: String) { createSchema(name: $name) { message } }`,
    { name: TAKEN_DATABASE }
  );
  await clickCreate(page);

  const progress = page.locator("#create-database-progress");
  await expect(progress).toContainText("could not be created");
  await expect(progress).toContainText("already exists");
  await progress.getByRole("button", { name: "Done" }).click();
  await expect(status(page)).toContainText("failed");
});

test("does not offer to delete the system database", async ({ page }) => {
  await openAsAdmin(page);
  await expect(
    page.getByRole("button", { name: "Edit database: _SYSTEM_" })
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Delete database: _SYSTEM_" })
  ).toHaveCount(0);
});

test("does not offer database management to anonymous users", async ({
  page,
}) => {
  await page.goto(route);
  await expect(
    page.getByRole("link", { name: "pet store", exact: true })
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: /(Create|Edit|Delete) database/ })
  ).toHaveCount(0);
});
