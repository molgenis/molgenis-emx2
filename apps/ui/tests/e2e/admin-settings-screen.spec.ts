import type { APIRequestContext, Page } from "@playwright/test";
import { request as apiRequest, expect, test } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import { addPasswordToUser, gql, RUN_ID, signinAdmin } from "./e2eUtils";
import { clickRowMenuAction, signout } from "./testUtils/testUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

const CRUD_KEY = `e2e-setting-crud-${RUN_ID}`;
const READ_KEY = `e2e-setting-read-${RUN_ID}`;
const SETTINGS_USER = `e2e-settings-user-${RUN_ID}`;

let api: APIRequestContext;

test.describe.configure({ mode: "serial" });

test.beforeAll(async () => {
  api = await apiRequest.newContext();
  await signinAdmin(api, route);
  await addPasswordToUser(api, route, SETTINGS_USER, SETTINGS_USER);
  await gql(
    api,
    `${route}api/graphql`,
    `mutation change($settings: [MolgenisSettingsInput]) {
      change(settings: $settings) { message }
    }`,
    { settings: [{ key: READ_KEY, value: "readable" }] }
  );
});

test.afterAll(async () => {
  await gql(
    api,
    `${route}api/graphql`,
    `mutation drop($settings: [DropSettingsInput]) {
      drop(settings: $settings) { message }
    }`,
    { settings: [{ key: CRUD_KEY }, { key: READ_KEY }] }
  ).catch((error) => console.error("could not remove settings:", error));
  await gql(
    api,
    `${route}api/graphql`,
    `mutation { removeUser(email: "${SETTINGS_USER}") { message } }`
  ).catch((error) =>
    console.error(`could not remove ${SETTINGS_USER}:`, error)
  );
  await api.dispose();
});

function settingRow(page: Page, key: string) {
  return page
    .getByRole("row")
    .filter({ has: page.getByRole("cell", { name: key, exact: true }) });
}

async function openViewModal(page: Page, key: string) {
  await clickRowMenuAction(page, settingRow(page, key), "View setting");
  await expect(page.locator("#setting-modal-view-key")).toHaveText(key);
}

test("admin creates, edits and deletes a setting", async ({ page }) => {
  await signinAdmin(page.request, route);
  await page.goto(`${route}admin/settings`);
  const row = settingRow(page, CRUD_KEY);

  await page.getByRole("button", { name: "Create setting" }).click();
  await page.locator("#setting-modal-key-input").fill(READ_KEY);
  await expect(page.getByRole("dialog")).toContainText("already exists");
  await expect(page.getByRole("button", { name: "Save" })).toBeDisabled();
  await page.locator("#setting-modal-key-input").fill(CRUD_KEY);
  await page.locator("#setting-modal-value-input").fill("first");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(row).toContainText("first");

  await clickRowMenuAction(page, row, "Edit setting");
  await expect(page.locator("#setting-modal-key-input")).toHaveCount(0);
  await expect(page.locator("#setting-modal-value-input")).toHaveValue("first");
  await page.locator("#setting-modal-value-input").fill("second");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(row).toContainText("second");

  await clickRowMenuAction(page, row, "Delete setting");
  await expect(page.getByRole("dialog")).toContainText(CRUD_KEY);
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "Delete" })
    .click();
  await expect(row).toHaveCount(0);
  await expect(settingRow(page, READ_KEY)).toBeVisible();
});

test("view action in the toolbar needs exactly one selected row", async ({
  page,
}) => {
  await signinAdmin(page.request, route);
  await page.goto(`${route}admin/settings`);
  const viewDetails = page.getByRole("button", { name: "View details" });
  const readRow = settingRow(page, READ_KEY).getByRole("checkbox");
  const localesRow = settingRow(page, "locales").getByRole("checkbox");
  await expect(viewDetails).toBeDisabled();

  await localesRow.check();
  await readRow.check();
  await expect(viewDetails).toBeDisabled();

  await localesRow.uncheck();
  await expect(viewDetails).toBeEnabled();
  await viewDetails.click();
  await expect(page.locator("#setting-modal-view-key")).toHaveText(READ_KEY);
  await expect(page.locator("#setting-modal-view-value")).toHaveText(
    "readable"
  );
});

test("copy the key and value from the view modal", async ({
  page,
  context,
}) => {
  await context.grantPermissions(["clipboard-read", "clipboard-write"]);
  await signinAdmin(page.request, route);
  await page.goto(`${route}admin/settings`);
  await openViewModal(page, READ_KEY);
  const clipboard = () => page.evaluate(() => navigator.clipboard.readText());

  await page.getByRole("button", { name: "Copy key" }).click();
  await expect(page.getByRole("dialog")).toContainText("Key copied");
  expect(await clipboard()).toBe(READ_KEY);

  await page.getByRole("button", { name: "Copy value" }).click();
  await expect(page.getByRole("dialog")).toContainText("Value copied");
  expect(await clipboard()).toBe("readable");
});

for (const action of ["View setting", "Edit setting"]) {
  test(`"${action}" opens the modal without showing a tooltip`, async ({
    page,
  }) => {
    await signinAdmin(page.request, route);
    await page.goto(`${route}admin/settings`);
    await clickRowMenuAction(page, settingRow(page, READ_KEY), action);
    await expect(page.getByRole("dialog")).toBeVisible();
    // tooltips open with a delay
    await page.waitForTimeout(1000);
    await expect(page.locator(".v-popper__popper--shown")).toHaveCount(0);
  });
}

test("explains it when the browser blocks the clipboard", async ({ page }) => {
  await page.addInitScript(() =>
    Object.defineProperty(navigator, "clipboard", { value: undefined })
  );
  await signinAdmin(page.request, route);
  await page.goto(`${route}admin/settings`);
  await openViewModal(page, READ_KEY);
  await page.getByRole("button", { name: "Copy key" }).click();
  await expect(page.locator("#setting-modal-error")).toContainText(
    "Could not copy the key"
  );
});

test("admin switches from viewing to editing the value", async ({ page }) => {
  await signinAdmin(page.request, route);
  await page.goto(`${route}admin/settings`);
  await openViewModal(page, READ_KEY);
  await expect(
    page.getByRole("dialog").getByRole("button", { name: /delete/i })
  ).toHaveCount(0);

  await page.getByRole("button", { name: "Edit value" }).click();
  await expect(page.locator("#setting-modal-key-input")).toHaveCount(0);
  await expect(page.locator("#setting-modal-value-input")).toBeFocused();
  await page.locator("#setting-modal-value-input").fill("readable, edited");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(settingRow(page, READ_KEY)).toContainText("readable, edited");
});

test("anonymous can sign in on the error page to open the settings", async ({
  page,
}) => {
  await page.goto(`${route}admin/settings`);
  await expect(
    page.getByText("The requested page could not be found.")
  ).toBeVisible();
  await page.getByRole("textbox", { name: "Username" }).fill("admin");
  await page.getByRole("textbox", { name: "Password" }).fill("admin");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(
    page.getByRole("heading", { name: "Settings management" })
  ).toBeVisible();
});

test("signed-in user without admin rights is told to get more permissions", async ({
  page,
}) => {
  await gql(
    page.request,
    `${route}api/graphql`,
    `mutation { signin(email: "${SETTINGS_USER}", password: "${SETTINGS_USER}") { status } }`
  );
  await page.goto(`${route}admin/settings`);
  await expect(
    page.getByText("The requested page could not be found.")
  ).toBeVisible();
  await expect(
    page.getByText("You might need more permissions to view this page.")
  ).toBeVisible();
  await expect(page.getByRole("textbox", { name: "Password" })).toHaveCount(0);
});

test("admin page is replaced by a message after signing out", async ({
  page,
}) => {
  await signinAdmin(page.request, route);
  await page.goto(`${route}admin/settings`);
  await expect(
    page.getByRole("heading", { name: "Settings management" })
  ).toBeVisible();

  await signout(page);
  await expect(
    page.getByText("The requested page could not be found.")
  ).toBeVisible();
  await expect(
    page.getByRole("heading", { name: "Settings management" })
  ).toHaveCount(0);

  await page.getByRole("button", { name: "Home" }).click();
  await expect(page.getByRole("button", { name: "Signin" })).toBeVisible();
  await expect(page).not.toHaveURL(/\/admin/);
});
