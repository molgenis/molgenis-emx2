import type { APIRequestContext, Page } from "@playwright/test";
import { request as apiRequest, expect, test } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import { deleteSchema, gql, RUN_ID, signinAdmin } from "./e2eUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

const SCHEMA = `schema editor test ${RUN_ID}`;
const SCHEMA_PATH = encodeURIComponent(SCHEMA);

interface ISavedColumn {
  name: string;
  columnType: string;
  refTableName?: string;
}

interface ISavedTable {
  name: string;
  columns: ISavedColumn[];
}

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
    `mutation change($tables: [MolgenisTableInput]) {
      change(tables: $tables) { message }
    }`,
    {
      tables: [
        {
          name: "Hospital",
          columns: [{ name: "name", key: 1 }, { name: "city" }],
        },
      ],
    }
  );
});

test.afterAll(async () => {
  await deleteSchema(api, route, SCHEMA);
  await api.dispose();
});

test.beforeEach(async ({ page }) => {
  await signinAdmin(page.request, route);
  await page.goto(`${route}${SCHEMA_PATH}/schema`);
  await expect(
    page.getByRole("heading", { name: "Hospital", exact: true })
  ).toBeVisible();
});

async function savedTables(): Promise<ISavedTable[]> {
  const response = await gql(
    api,
    `${route}${SCHEMA_PATH}/graphql`,
    `{ _schema { tables { name columns { name columnType refTableName } } } }`
  );
  return response._schema.tables.map((table: ISavedTable) => ({
    ...table,
    columns: table.columns.filter((column) => !column.name.startsWith("mg_")),
  }));
}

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

async function save(page: Page) {
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Schema saved")).toBeVisible();
}

test("a manager adds a table with a reference column", async ({ page }) => {
  await page.getByRole("button", { name: "Add table" }).click();
  await page.locator("#table-modal-name-input").fill("Patient");
  await page.getByRole("button", { name: "Apply" }).click();

  await page.getByRole("button", { name: "Add column" }).last().click();
  await page.locator("#column-modal-name-input").fill("id");
  await chooseOption(page, "column-modal-key-input", "1");
  await page.getByRole("button", { name: "Apply" }).click();

  await page.getByRole("button", { name: "Add column after id" }).click();
  await page.locator("#column-modal-name-input").fill("hospital");
  await chooseOption(page, "column-modal-type-input", "REF");
  await chooseOption(page, "column-modal-ref-table-input", "Hospital");
  await page.getByRole("button", { name: "Apply" }).click();

  await expect(
    page.getByRole("button", { name: /^ref\s*to\s*Hospital$/ })
  ).toBeVisible();
  await save(page);

  const patient = (await savedTables()).find(
    (table) => table.name === "Patient"
  );
  expect(patient?.columns.map((column) => column.name)).toEqual([
    "id",
    "hospital",
  ]);
  expect(patient?.columns[1]).toMatchObject({
    columnType: "REF",
    refTableName: "Hospital",
  });
});

function hospitalColumnNames(page: Page) {
  return page
    .locator(`[id="schema-table-Hospital"] table`)
    .last()
    .locator("tbody tr td:first-child span.break-words")
    .allInnerTexts();
}

test("a manager reorders columns by drag and drop and by keyboard", async ({
  page,
}) => {
  await page
    .getByRole("button", { name: /Reorder column city/ })
    .dragTo(page.getByRole("button", { name: /Reorder column name/ }));
  await expect.poll(() => hospitalColumnNames(page)).toEqual(["city", "name"]);
  await save(page);
  const hospital = (await savedTables()).find(
    (table) => table.name === "Hospital"
  );
  expect(hospital?.columns.map((column) => column.name)).toEqual([
    "city",
    "name",
  ]);

  await page.getByRole("button", { name: /Reorder column city/ }).focus();
  await page.keyboard.press("ArrowDown");
  await expect.poll(() => hospitalColumnNames(page)).toEqual(["name", "city"]);
  await expect(
    page.getByRole("button", { name: /Reorder column city/ })
  ).toBeFocused();
  await save(page);
});

test("a manager deletes a column and resets unsaved changes", async ({
  page,
}) => {
  await page.getByRole("button", { name: "Delete column city" }).click();
  await expect(
    page.getByText("You have unsaved changes to the schema.")
  ).toBeVisible();
  await page.getByRole("button", { name: "Reset" }).click();
  await expect(
    page.getByText("You have unsaved changes to the schema.")
  ).toBeHidden();

  await page.getByRole("button", { name: "Delete column city" }).click();
  await save(page);

  const hospital = (await savedTables()).find(
    (table) => table.name === "Hospital"
  );
  expect(hospital?.columns.map((column) => column.name)).toEqual(["name"]);
});
