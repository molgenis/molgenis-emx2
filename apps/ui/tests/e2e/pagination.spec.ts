import type { APIRequestContext } from "@playwright/test";
import { request as apiRequest, expect, test } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import {
  createSchemaFromTemplate,
  deleteSchema,
  RUN_ID,
  signinAdmin,
} from "./e2eUtils";
import { clickRowMenuAction } from "./testUtils/testUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

let api: APIRequestContext;

const SCHEMA = `pagination test ${RUN_ID}`;
const SCHEMA_PATH = encodeURIComponent(SCHEMA);

test.beforeAll(async () => {
  api = await apiRequest.newContext();
  await signinAdmin(api, route);
  await createSchemaFromTemplate(api, route, SCHEMA, "PET_STORE");
});

test.afterAll(async () => {
  await deleteSchema(api, route, SCHEMA);
  await api.dispose();
});

test("deleting the only row on the last page shows the new last page", async ({
  page,
}) => {
  await signinAdmin(page.request, route);
  await page.goto(`${route}${SCHEMA_PATH}/Tag?_pagesize=10`);
  await page.getByRole("link", { name: "Go to page 2" }).click();
  await expect(page.getByText("Showing 11 to 11 of 11 items")).toBeVisible();

  await clickRowMenuAction(page, page.getByRole("row").last(), "Delete");
  await page.getByRole("button", { name: "Delete", exact: true }).click();

  await expect(page.getByText("Showing 1 to 10 of 10 items")).toBeVisible();
});
