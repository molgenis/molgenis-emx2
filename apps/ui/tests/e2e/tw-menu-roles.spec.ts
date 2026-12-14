import { test, expect, request as apiRequest } from "@playwright/test";
import type { APIRequestContext } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import {
  addPasswordToUser,
  createSchemaFromTemplate,
  deleteSchema,
  dropAnonymousFromTestSchema,
  gql,
  RUN_ID,
  signinAdmin,
} from "./e2eUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

let api: APIRequestContext;

test.describe.configure({ mode: "serial" });
// the first visit to the shacl page can compile it on a cold dev server
test.setTimeout(60000);

const ROLE_USER = `menu-editor-${RUN_ID}`;
const ROLE_USER_PASSWORD = "menu-editor";
const ROLE_SCHEMA = `menu roles ${RUN_ID}`;
const ROLE_SCHEMA_PATH = encodeURIComponent(ROLE_SCHEMA);
const OTHER_ROLE_SCHEMA = `menu roles other ${RUN_ID}`;
const OTHER_ROLE_SCHEMA_PATH = encodeURIComponent(OTHER_ROLE_SCHEMA);

async function setMenu(schemaPath: string, menu: object[]) {
  await gql(
    api,
    `${route}${schemaPath}/graphql`,
    `mutation change($settings: [MolgenisSettingsInput]) {
      change(settings: $settings) { message }
    }`,
    { settings: [{ key: "tw-menu", value: JSON.stringify(menu) }] }
  );
}

async function addEditor(schemaPath: string) {
  await gql(
    api,
    `${route}${schemaPath}/graphql`,
    `mutation change($members: [MolgenisMembersInput]) {
      change(members: $members) { message }
    }`,
    { members: [{ email: ROLE_USER, role: "Editor" }] }
  );
}

test.beforeAll(async () => {
  api = await apiRequest.newContext({
    storageState: { cookies: [], origins: [] },
  });
  await signinAdmin(api, route);
  await addPasswordToUser(api, route, ROLE_USER, ROLE_USER_PASSWORD);

  for (const schema of [ROLE_SCHEMA, OTHER_ROLE_SCHEMA]) {
    const schemaPath = encodeURIComponent(schema);
    await createSchemaFromTemplate(api, route, schema, "PET_STORE");
    await dropAnonymousFromTestSchema(api, route, schemaPath);
    await addEditor(schemaPath);
  }

  await setMenu(ROLE_SCHEMA_PATH, [
    { label: "Tables", location: `/${ROLE_SCHEMA_PATH}` },
    { label: "Pets", location: `/${ROLE_SCHEMA_PATH}/Pet`, role: "Viewer" },
    {
      label: "Up/Download",
      location: `${ROLE_SCHEMA_PATH}/updownload`,
      linkType: "internalPageLink",
      role: "Editor",
    },
    {
      label: "Admin",
      location: "",
      role: "Manager",
      submenu: [
        {
          label: "Settings",
          location: `${ROLE_SCHEMA_PATH}/settings`,
          linkType: "internalPageLink",
          role: "Manager",
        },
      ],
    },
    // the shacl page does not load the session itself, so only the layout
    // can load the roles for the other schema after this navigation
    {
      label: "Other schema",
      location: `/${OTHER_ROLE_SCHEMA_PATH}/shacl`,
      linkType: "spaLink",
    },
  ]);
  await setMenu(OTHER_ROLE_SCHEMA_PATH, [
    {
      label: "Orders",
      location: `/${OTHER_ROLE_SCHEMA_PATH}/Order`,
      role: "Viewer",
    },
  ]);
});

test.afterAll(async () => {
  await deleteSchema(api, route, ROLE_SCHEMA);
  await deleteSchema(api, route, OTHER_ROLE_SCHEMA);
  await api.dispose();
});

test.beforeEach(async ({ page }) => {
  await gql(
    page.request,
    `${route}graphql`,
    `mutation signin($email: String, $password: String) {
      signin(email: $email, password: $password) { status }
    }`,
    { email: ROLE_USER, password: ROLE_USER_PASSWORD }
  );
  await page.goto(`${route}${ROLE_SCHEMA_PATH}`);
  await page.waitForLoadState("networkidle");
});

test("an editor sees the items for the Viewer and Editor roles", async ({
  page,
}) => {
  await expect(
    page.getByRole("link", { name: "Pets", exact: true })
  ).toBeVisible();
  await expect(
    page.getByRole("link", { name: "Up/Download", exact: true })
  ).toBeVisible();
  await expect(page.getByRole("button", { name: "Admin" })).toHaveCount(0);
});

test("after navigating to another schema, the menu uses the roles there", async ({
  page,
}) => {
  const otherSchemaUrl = new RegExp(`/${OTHER_ROLE_SCHEMA_PATH}/shacl$`);
  // a cold dev server may reload the page while it compiles the shacl page,
  // which drops the click, so click again until it lands
  await expect(async () => {
    if (!otherSchemaUrl.test(page.url())) {
      await page
        .getByRole("link", { name: "Other schema" })
        .click({ timeout: 2000 });
    }
    await expect(page).toHaveURL(otherSchemaUrl, { timeout: 10000 });
  }).toPass({ timeout: 45000 });

  await expect(
    page.getByRole("link", { name: "Orders", exact: true })
  ).toBeVisible();
});
