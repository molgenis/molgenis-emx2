import type { APIRequestContext, Page } from "@playwright/test";
import { request as apiRequest, expect, test } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import {
  addPasswordToUser,
  deleteSchema,
  dropAnonymousFromTestSchema,
  gql,
  RUN_ID,
  signinAdmin,
} from "./e2eUtils";
import { clickRowMenuAction, signout } from "./testUtils/testUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

const SCHEMA = `members settings ${RUN_ID}`;
const SCHEMA_PATH = encodeURIComponent(SCHEMA);
const MANAGER = `e2e-settings-manager-${RUN_ID}`;
const EDITOR = `e2e-settings-editor-${RUN_ID}`;
const NEW_MEMBER = `e2e-settings-new-${RUN_ID}`;
const CUSTOM_ROLE = "SettingsRole";
const SETTING_KEY = `e2e-schema-setting-${RUN_ID}`;
const PASSWORD = "e2e-settings-page";

let api: APIRequestContext;

test.describe.configure({ mode: "serial" });

test.beforeAll(async () => {
  api = await apiRequest.newContext();
  await signinAdmin(api, route);
  await gql(
    api,
    `${route}graphql`,
    `mutation create($name: String) { createSchema(name: $name) { message } }`,
    { name: SCHEMA }
  );
  await dropAnonymousFromTestSchema(api, route, SCHEMA_PATH);
  for (const user of [MANAGER, EDITOR]) {
    await addPasswordToUser(api, route, user, PASSWORD);
  }
  await gql(
    api,
    `${route}${SCHEMA_PATH}/graphql`,
    `mutation change($roles: [MolgenisRoleInput], $members: [MolgenisMembersInput]) {
      change(roles: $roles, members: $members) { message }
    }`,
    {
      roles: [{ name: CUSTOM_ROLE }],
      members: [
        { email: MANAGER, role: "Manager" },
        { email: EDITOR, role: "Editor" },
      ],
    }
  );
});

test.afterAll(async () => {
  await deleteSchema(api, route, SCHEMA);
  for (const user of [MANAGER, EDITOR, NEW_MEMBER]) {
    await gql(
      api,
      `${route}api/graphql`,
      `mutation { removeUser(email: "${user}") { message } }`
    ).catch((error) => console.error(`could not remove ${user}:`, error));
  }
  await api.dispose();
});

async function signin(page: Page, user: string) {
  await gql(
    page.request,
    `${route}api/graphql`,
    `mutation { signin(email: "${user}", password: "${PASSWORD}") { status } }`
  );
}

test("manager can open the settings and the tab follows the section", async ({
  page,
}) => {
  await signin(page, MANAGER);
  await page.goto(`${route}${SCHEMA_PATH}/settings`);
  const navigation = page.getByRole("navigation", {
    name: "Settings sections",
  });
  const members = navigation.getByRole("link", { name: "Members" });
  const advanced = navigation.getByRole("link", { name: "Advanced Settings" });
  await expect(members).toHaveAttribute("aria-current", "page");

  await advanced.click();
  await expect(page).toHaveURL(/\/settings\/advancedSettings$/);
  await expect(advanced).toHaveAttribute("aria-current", "page");
  await expect(members).not.toHaveAttribute("aria-current");
  await expect(
    page.getByRole("heading", { name: "Settings management" })
  ).toBeVisible();
});

test("manager lands on the settings after signing in", async ({ page }) => {
  await page.goto(`${route}${SCHEMA_PATH}/settings`);
  await expect(
    page.getByText("The requested page could not be found.")
  ).toBeVisible();
  await expect(page.getByText(SCHEMA)).toHaveCount(0);
  await page.getByRole("textbox", { name: "Username" }).fill(MANAGER);
  await page.getByRole("textbox", { name: "Password" }).fill(PASSWORD);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(
    page
      .getByRole("navigation", { name: "Settings sections" })
      .getByRole("link", { name: "Members" })
  ).toBeVisible();
});

async function expectNotAuthorized(page: Page) {
  await expect(
    page.getByText("The requested page could not be found.")
  ).toBeVisible();
  await expect(
    page.getByText("You might need more permissions to view this page.")
  ).toBeVisible();
  await expect(page.getByText(SCHEMA)).toHaveCount(0);
  await expect(page.getByRole("textbox", { name: "Password" })).toHaveCount(0);
}

test("editor is told the settings are not available", async ({ page }) => {
  await signin(page, EDITOR);
  await page.goto(`${route}${SCHEMA_PATH}/settings`);
  await expectNotAuthorized(page);
  await page.getByRole("button", { name: "Home" }).click();
  await expect(page.getByRole("button", { name: "Account" })).toBeVisible();
  await expect(page).not.toHaveURL(/\/settings/);
});

test("editor who signs in to open the settings does not get the login again", async ({
  page,
}) => {
  await page.goto(`${route}${SCHEMA_PATH}/settings`);
  await page.getByRole("textbox", { name: "Username" }).fill(EDITOR);
  await page.getByRole("textbox", { name: "Password" }).fill(PASSWORD);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expectNotAuthorized(page);
});

test("the sign-in button returns to the settings when OIDC is enabled", async ({
  page,
}) => {
  await page.route("**/api/graphql", async (request) => {
    const response = await request.fetch();
    const body = await response.text();
    await request.fulfill({
      response,
      body: body.replace(
        /("key"\s*:\s*"isOidcEnabled"\s*,\s*"value"\s*:\s*)"false"/,
        '$1"true"'
      ),
    });
  });
  await page.route("**/oidc-login?**", (request) =>
    request.fulfill({ body: "OIDC provider" })
  );
  await page.goto(`${route}${SCHEMA_PATH}/settings`);
  const settingsUrl = page.url();

  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(page).toHaveURL(/\/oidc-login\?/);
  expect(new URL(page.url()).searchParams.get("redirect")).toBe(settingsUrl);
});

test("a failed permission check is not shown as a missing page", async ({
  page,
}) => {
  await signin(page, MANAGER);
  await page.route(`**/${SCHEMA_PATH}/graphql`, (request) =>
    request.fulfill({ status: 500, body: "{}" })
  );
  await page.goto(`${route}${SCHEMA_PATH}/settings`);
  await expect(
    page
      .locator("#__nuxt")
      .getByText("Your permissions for this page could not be loaded.")
  ).toBeVisible();
});

test("members are replaced by a message after signing out", async ({
  page,
}) => {
  await signin(page, MANAGER);
  await page.goto(`${route}${SCHEMA_PATH}/settings/members`);
  await expect(row(page, EDITOR)).toBeVisible();

  await signout(page);
  await expect(
    page.getByText("The requested page could not be found.")
  ).toBeVisible();
  await expect(page.getByText(EDITOR)).toHaveCount(0);

  await page.getByRole("button", { name: "Home" }).click();
  await expect(page.getByRole("button", { name: "Signin" })).toBeVisible();
  await expect(page).not.toHaveURL(/\/settings/);
});

function row(page: Page, text: string) {
  return page.getByRole("row").filter({ hasText: text });
}

async function chooseRole(page: Page, role: string) {
  await page.locator("#member-modal-role-input").click();
  await page
    .locator("#listbox-member-modal-role-input-panel")
    .getByRole("option", { name: role, exact: true })
    .click();
}

test("manager adds, edits and removes a member", async ({ page }) => {
  await signin(page, MANAGER);
  await page.goto(`${route}${SCHEMA_PATH}/settings/members`);
  await expect(row(page, EDITOR)).toContainText("Editor");
  const memberRow = row(page, NEW_MEMBER);

  await page.getByRole("button", { name: "Add member" }).click();
  await page.locator("#member-modal-username-input").fill(NEW_MEMBER);
  await expect(page.getByRole("button", { name: "Save" })).toBeDisabled();
  await chooseRole(page, "Viewer");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(memberRow).toContainText("Viewer");

  await clickRowMenuAction(page, memberRow, "Edit member");
  await expect(page.locator("#member-modal-username-input")).toHaveCount(0);
  await chooseRole(page, "Aggregator");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(memberRow).toHaveCount(1);
  await expect(memberRow).toContainText("Aggregator");

  await clickRowMenuAction(page, memberRow, "Remove member");
  await expect(page.getByRole("dialog")).toContainText(NEW_MEMBER);
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "Remove" })
    .click();
  await expect(memberRow).toHaveCount(0);
  await expect(row(page, EDITOR)).toBeVisible();
});

test("manager is only offered the roles a manager can assign", async ({
  page,
}) => {
  await signin(page, MANAGER);
  await page.goto(`${route}${SCHEMA_PATH}/settings/members`);
  await page.getByRole("button", { name: "Add member" }).click();
  await page.locator("#member-modal-role-input").click();
  const options = page.locator("#listbox-member-modal-role-input-panel");
  await expect(
    options.getByRole("option", { name: "Editor", exact: true })
  ).toBeVisible();
  for (const role of ["Manager", "Owner", CUSTOM_ROLE]) {
    await expect(
      options.getByRole("option", { name: role, exact: true })
    ).toHaveCount(0);
  }
  await page.getByRole("button", { name: "Cancel" }).click();

  await clickRowMenuAction(page, row(page, MANAGER), "Remove member");
  await expect(page.locator("#remove-members-error")).toContainText(
    "You do not have permission"
  );
  await expect(
    page.getByRole("dialog").getByRole("button", { name: "Remove" })
  ).toBeDisabled();
});

test("admin changes a system role into a custom role", async ({ page }) => {
  await signinAdmin(page.request, route);
  await page.goto(`${route}${SCHEMA_PATH}/settings/members`);
  const editorRow = row(page, EDITOR);
  for (const role of [CUSTOM_ROLE, "Editor"]) {
    await clickRowMenuAction(page, editorRow, "Edit member");
    await chooseRole(page, role);
    await page.getByRole("button", { name: "Save" }).click();
    await expect(editorRow).toContainText(role);
    await expect(editorRow).toHaveCount(1);
  }
});

test("adding a member warns when it replaces a role", async ({ page }) => {
  await signin(page, MANAGER);
  await page.goto(`${route}${SCHEMA_PATH}/settings/members`);
  await page.getByRole("button", { name: "Add member" }).click();
  await page.locator("#member-modal-username-input").fill(EDITOR);
  await chooseRole(page, "Editor");
  await expect(page.getByRole("dialog")).toContainText("already has the role");
  await expect(page.getByRole("button", { name: "Save" })).toBeDisabled();

  await chooseRole(page, "Viewer");
  await expect(page.getByRole("dialog")).toContainText(
    "Saving replaces it with 'Viewer'"
  );
  await expect(page.getByRole("button", { name: "Save" })).toBeEnabled();
});

test("manager creates, edits and deletes a setting of this schema only", async ({
  page,
}) => {
  await signin(page, MANAGER);
  await page.goto(`${route}${SCHEMA_PATH}/settings/advancedSettings`);
  const settingRow = row(page, SETTING_KEY);
  await expect(page.getByText("No records found")).toBeVisible();

  await page.getByRole("button", { name: "Create setting" }).click();
  await page.locator("#setting-modal-key-input").fill(SETTING_KEY);
  await page.locator("#setting-modal-value-input").fill("first");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(settingRow).toContainText("first");

  const system = await gql(api, `${route}api/graphql`, `{ _settings { key } }`);
  expect(system._settings).not.toContainEqual({ key: SETTING_KEY });

  await clickRowMenuAction(page, settingRow, "Edit setting");
  await page.locator("#setting-modal-value-input").fill("second");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(settingRow).toContainText("second");

  await clickRowMenuAction(page, settingRow, "Delete setting");
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "Delete" })
    .click();
  await expect(settingRow).toHaveCount(0);
});

for (const section of ["members", "advancedSettings"]) {
  test(`editor cannot open ${section} directly`, async ({ page }) => {
    await signin(page, EDITOR);
    await page.goto(`${route}${SCHEMA_PATH}/settings/${section}`);
    await expectNotAuthorized(page);
  });
}
