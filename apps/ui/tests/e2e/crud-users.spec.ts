import type { APIRequestContext, Page } from "@playwright/test";
import { request as apiRequest, expect, test } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import { deleteSchema, gql, RUN_ID, signinAdmin } from "./e2eUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

const E2E_TEST_USER = `e2e-test-user-${RUN_ID}`;
const SCHEMA = `user crud test ${RUN_ID}`;
const SCHEMA_PATH = encodeURIComponent(SCHEMA);
const CUSTOM_ROLE = "Cardiologist";

let api: APIRequestContext;

test.describe.configure({ mode: "serial" });

test.beforeAll(async () => {
  api = await apiRequest.newContext();
  await signinAdmin(api, route);
  await gql(
    api,
    `${route}api/graphql`,
    `mutation create($name: String) { createSchema(name: $name) { message } }`,
    { name: SCHEMA }
  );
  await gql(
    api,
    `${route}${SCHEMA_PATH}/graphql`,
    `mutation change($tables: [MolgenisTableInput], $roles: [MolgenisRoleInput]) {
      change(tables: $tables, roles: $roles) { message }
    }`,
    {
      tables: [
        {
          name: "Hospital",
          columns: [{ name: "name", key: 1 }, { name: "city" }],
        },
        {
          name: "Doctor",
          columns: [
            { name: "id", key: 1 },
            { name: "name" },
            { name: "hospital", columnType: "REF", refTableName: "Hospital" },
          ],
        },
        {
          name: "Patient",
          columns: [
            { name: "id", key: 1 },
            { name: "name" },
            { name: "doctor", columnType: "REF", refTableName: "Doctor" },
          ],
        },
      ],
      roles: [{ name: CUSTOM_ROLE, permissions: [] }],
    }
  );
});

test.afterAll(async () => {
  await deleteSchema(api, route, SCHEMA);
  await gql(
    api,
    `${route}api/graphql`,
    `mutation { removeUser(email: "${E2E_TEST_USER}") { message } }`
  ).catch(() => undefined);
  await api.dispose();
});

test.beforeEach(async ({ page }) => {
  await signinAdmin(page.request, route);
  await page.goto(`${route}admin`);
  await expect(page.getByRole("button", { name: "Account" })).toBeVisible();
});

async function chooseOption(page: Page, fieldId: string, option: string) {
  await page.locator(`[id="${fieldId}"]`).click();
  await page.locator(`[id="listbox-${fieldId}-options-search"]`).fill(option);
  await page
    .locator(`[id="listbox-${fieldId}-panel"]`)
    .getByRole("option", { name: option, exact: true })
    .click();
  await page.locator("#modal-title").click();
  await expect(page.locator(`[id="listbox-${fieldId}-panel"]`)).toBeHidden();
}

async function addRole(page: Page, role: string) {
  await chooseOption(page, "user-modal-role-schema-input", SCHEMA);
  await chooseOption(page, "user-modal-role-name-input", role);
  await page.getByRole("button", { name: "Add role" }).click();
}

async function openEditUserModal(page: Page) {
  await page
    .getByRole("searchbox", { name: "Search users" })
    .fill(E2E_TEST_USER);
  await page.getByRole("cell", { name: E2E_TEST_USER, exact: true }).hover();
  await page
    .getByRole("button", { name: `Edit user: ${E2E_TEST_USER}` })
    .click();
}

function userRow(page: Page) {
  return page.getByRole("row").filter({
    has: page.getByRole("cell", { name: E2E_TEST_USER, exact: true }),
  });
}

function assignedRole(page: Page, role: string) {
  return page
    .locator("#user-modal-roles")
    .getByRole("row")
    .filter({ hasText: SCHEMA })
    .filter({ has: page.getByRole("cell", { name: role, exact: true }) });
}

test("user crud", async ({ page }) => {
  await expect(
    page.getByRole("cell", { name: "anonymous", exact: true }),
    "Expected anonymous user to be listed"
  ).toBeVisible();

  await expect(
    page.getByRole("cell", { name: "admin", exact: true }),
    "the signed-in user should not be listed"
  ).toHaveCount(0);

  await page.getByRole("button", { name: "Create user" }).click();
  await page.locator("#new-user-modal-username-input").fill(E2E_TEST_USER);
  await page.locator("#new-user-modal-password-input").fill("short");
  await expect(
    page.getByText("Password must be at least 8 characters")
  ).toBeVisible();
  await page.locator("#new-user-modal-password-input").fill("testtest");
  await page.locator("#new-user-modal-password-repeat-input").fill("testtest");
  await page.getByRole("button", { name: "Save" }).click();

  await openEditUserModal(page);
  await addRole(page, "Viewer");
  await addRole(page, CUSTOM_ROLE);
  await page
    .locator("#user-modal-enabled")
    .getByText("Disabled", { exact: true })
    .click();
  await page.getByRole("button", { name: "Save" }).click();

  await expect(userRow(page)).toContainText("false");

  await openEditUserModal(page);
  await expect(assignedRole(page, "Viewer")).toHaveCount(1);
  await expect(assignedRole(page, CUSTOM_ROLE)).toHaveCount(1);
  await chooseOption(page, "user-modal-role-schema-input", SCHEMA);
  await chooseOption(page, "user-modal-role-name-input", "Editor");
  await expect(
    page.getByText(`Adding Editor replaces Viewer in '${SCHEMA}'`)
  ).toBeVisible();
  await page.getByRole("button", { name: "Add role" }).click();
  await page
    .getByRole("button", { name: `Remove role ${CUSTOM_ROLE} in ${SCHEMA}` })
    .click();
  await page
    .locator("#user-modal-enabled")
    .getByText("Enabled", { exact: true })
    .click();
  await page.getByRole("button", { name: "Save" }).click();

  await expect(userRow(page)).toContainText("true");

  await openEditUserModal(page);
  await expect(assignedRole(page, "Editor")).toHaveCount(1);
  await expect(assignedRole(page, "Viewer")).toHaveCount(0);
  await expect(assignedRole(page, CUSTOM_ROLE)).toHaveCount(0);
  await page.getByRole("button", { name: "Cancel" }).click();

  await userRow(page).hover();
  await page
    .getByRole("button", { name: `Delete user: ${E2E_TEST_USER}` })
    .click();
  await page.getByRole("button", { name: "Delete", exact: true }).click();
  await expect(
    page.getByRole("button", { name: `Edit user: ${E2E_TEST_USER}` })
  ).not.toBeVisible();
});
