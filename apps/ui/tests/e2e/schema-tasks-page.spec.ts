import type { APIRequestContext, Page } from "@playwright/test";
import { request as apiRequest, expect, test } from "@playwright/test";
import playwrightConfig from "../../playwright.config";
import {
  addPasswordToUser,
  deleteSchema,
  gql,
  RUN_ID,
  signinAdmin,
} from "./e2eUtils";
import { clickRowMenuAction, signout } from "./testUtils/testUtils";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

const SCHEMA = `tasks page ${RUN_ID}`;
const TASKS_PATH = `${encodeURIComponent(SCHEMA)}/tasks`;
const MANAGER = `e2e-tasks-manager-${RUN_ID}`;
const PASSWORD = "e2e-tasks-page";
const SCRIPT = `e2e script ${RUN_ID}`;
const SCRIPT_COPY = `${SCRIPT} copy`;
const SLOW_SCRIPT = `e2e slow script ${RUN_ID}`;
const OUTPUT = `output of ${RUN_ID}`;
const PARAMETERS = `parameters-${RUN_ID}`;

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
  await addPasswordToUser(api, route, MANAGER, PASSWORD);
  await gql(
    api,
    `${route}${encodeURIComponent(SCHEMA)}/graphql`,
    `mutation change($members: [MolgenisMembersInput]) {
      change(members: $members) { message }
    }`,
    { members: [{ email: MANAGER, role: "Manager" }] }
  );
  await gql(
    api,
    `${route}_SYSTEM_/graphql`,
    `mutation insert($scripts: [ScriptsInput]) {
      insert(Scripts: $scripts) { message }
    }`,
    {
      scripts: [
        { name: SCRIPT, type: { name: "bash" }, script: `echo "${OUTPUT}"` },
        // exec, so that cancelling stops the sleep and not only the shell around it
        {
          name: SLOW_SCRIPT,
          type: { name: "bash" },
          script: "exec sleep 30",
        },
      ],
    }
  );
});

test.afterAll(async () => {
  await deleteSchema(api, route, SCHEMA);
  await deleteJobs(SCRIPT);
  await deleteJobs(SLOW_SCRIPT);
  await gql(
    api,
    `${route}_SYSTEM_/graphql`,
    `mutation remove($scripts: [ScriptsInput]) {
      delete(Scripts: $scripts) { message }
    }`,
    {
      scripts: [{ name: SCRIPT }, { name: SCRIPT_COPY }, { name: SLOW_SCRIPT }],
    }
  ).catch((error) => console.error("could not remove the scripts:", error));
  await gql(
    api,
    `${route}api/graphql`,
    `mutation { removeUser(email: "${MANAGER}") { message } }`
  ).catch((error) => console.error(`could not remove ${MANAGER}:`, error));
  await api.dispose();
});

interface Job {
  id: string;
  parameters?: string;
  status: { name: string };
}

async function getJobs(script = SCRIPT): Promise<Job[]> {
  const data = await gql(
    api,
    `${route}_SYSTEM_/graphql`,
    `query jobs($filter: JobsFilter) { Jobs(filter: $filter) { id parameters status { name } } }`,
    { filter: { script: { equals: script } } }
  );
  return data.Jobs ?? [];
}

async function deleteJobs(script: string) {
  const jobs = await getJobs(script);
  if (jobs.length) {
    await gql(
      api,
      `${route}_SYSTEM_/graphql`,
      `mutation remove($jobs: [JobsInput]) { delete(Jobs: $jobs) { message } }`,
      { jobs: jobs.map(({ id }) => ({ id })) }
    );
  }
}

async function openTasks(page: Page, tab: "" | "/scripts" | "/jobs" = "") {
  await signinAdmin(page.request, route);
  await page.goto(`${route}${TASKS_PATH}${tab}`);
}

function rowOf(page: Page, cell: string) {
  return page.getByRole("row").filter({
    has: page.getByRole("cell", { name: cell, exact: true }),
  });
}

test("admin sees the scripts first and can switch to the jobs", async ({
  page,
}) => {
  await openTasks(page);
  const navigation = page.getByRole("navigation", { name: "Jobs and scripts" });
  const scripts = navigation.getByRole("link", { name: "Scripts" });
  const jobs = navigation.getByRole("link", { name: "Jobs" });
  await expect(scripts).toHaveAttribute("aria-current", "page");
  await expect(rowOf(page, SCRIPT)).toBeVisible();
  await expect(page.getByRole("button", { name: "Columns" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Download" })).toBeVisible();

  await jobs.click();
  await expect(page).toHaveURL(/\/tasks\/jobs$/);
  await expect(jobs).toHaveAttribute("aria-current", "page");
  await expect(
    page.getByRole("searchbox", { name: "Search Jobs" })
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Add", exact: true })
  ).toHaveCount(0);
});

test("running a script shows its output in the modal", async ({ page }) => {
  await openTasks(page, "/scripts");
  await page.getByRole("searchbox", { name: "Search Scripts" }).fill(SCRIPT);
  await clickRowMenuAction(page, rowOf(page, SCRIPT), "Run");

  const modal = page.getByRole("dialog");
  await modal.getByLabel("Parameters (optional)").fill(PARAMETERS);
  await modal.getByRole("button", { name: "Submit" }).click();
  await expect(modal.getByText(OUTPUT, { exact: true })).toBeVisible();

  const jobs = await getJobs();
  expect(jobs.map(({ parameters }) => parameters)).toEqual([PARAMETERS]);

  await modal.getByRole("link", { name: "View all jobs" }).click();
  await expect(page).toHaveURL(/\/tasks\/jobs$/);
  await expect(rowOf(page, PARAMETERS)).toBeVisible();
});

test("cancel closes the modal without running the script", async ({ page }) => {
  await openTasks(page, "/scripts");
  await clickRowMenuAction(page, rowOf(page, SCRIPT), "Run");
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "Cancel" })
    .click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  expect(await getJobs()).toHaveLength(1);
});

test("a script can be copied and deleted", async ({ page }) => {
  await openTasks(page, "/scripts");
  await clickRowMenuAction(page, rowOf(page, SCRIPT), "Copy");
  await page.getByRole("textbox", { name: "Name Required" }).fill(SCRIPT_COPY);
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await page.getByText("inserted Scripts").waitFor();
  await page.getByRole("button", { name: "Cancel" }).click();

  const copy = rowOf(page, SCRIPT_COPY);
  await expect(copy).toBeVisible();
  await clickRowMenuAction(page, copy, "Delete");
  await page.getByRole("button", { name: "Delete", exact: true }).click();
  await expect(copy).toHaveCount(0);
  await expect(rowOf(page, SCRIPT)).toBeVisible();
});

test("a job can be viewed and deleted, and nothing else", async ({ page }) => {
  await openTasks(page, "/jobs");
  await page.getByRole("searchbox", { name: "Search Jobs" }).fill(PARAMETERS);
  const job = rowOf(page, PARAMETERS);
  await job.getByRole("button", { name: /^Row actions/ }).click();
  const menu = page.getByRole("list", { name: /^Row actions/ });
  await expect(menu.getByRole("button")).toHaveText(["View details", "Delete"]);

  await menu.getByRole("button", { name: "View details" }).click();
  const modal = page.getByRole("dialog");
  await expect(modal.getByText(OUTPUT, { exact: true })).toBeVisible();
  await modal.getByRole("button", { name: "Close", exact: true }).click();

  await clickRowMenuAction(page, job, "Delete");
  await page.getByRole("button", { name: "Delete", exact: true }).click();
  await expect(job).toHaveCount(0);
  expect(await getJobs()).toHaveLength(0);
});

async function startSlowJob(page: Page, parameters: string) {
  await signinAdmin(page.request, route);
  const response = await page.request.post(
    `/api/scripts/${encodeURIComponent(SLOW_SCRIPT)}`,
    { data: parameters }
  );
  await expect(response).toBeOK();
  const { id } = await response.json();
  await expect
    .poll(async () => {
      const jobs = await getJobs(SLOW_SCRIPT);
      return jobs.find((job) => job.id === id)?.status.name;
    })
    .toBe("RUNNING");
  return id;
}

test("a running job can be cancelled", async ({ page }) => {
  const parameters = `cancel-${RUN_ID}`;
  await startSlowJob(page, parameters);
  await openTasks(page, "/jobs");
  const job = rowOf(page, parameters);
  const running = job.getByRole("cell", { name: "RUNNING", exact: true });
  await expect(running).toBeVisible();

  await clickRowMenuAction(page, job, "Cancel job");
  await expect(running).toHaveCount(0);
  await job.getByRole("button", { name: /^Row actions/ }).click();
  await expect(
    page.getByRole("list", { name: /^Row actions/ }).getByRole("button")
  ).toHaveText(["View details", "Delete"]);
});

test("the jobs are reloaded when a job ends while its details are open", async ({
  page,
}) => {
  const parameters = `details-${RUN_ID}`;
  const id = await startSlowJob(page, parameters);
  await openTasks(page, "/jobs");
  const job = rowOf(page, parameters);
  const running = job.getByRole("cell", { name: "RUNNING", exact: true });
  await expect(running).toBeVisible();

  await clickRowMenuAction(page, job, "View details");
  await expect(page.getByRole("dialog")).toBeVisible();
  const response = await page.request.post(`/api/tasks/${id}/cancel`);
  await expect(response).toBeOK();
  await expect(running).toHaveCount(0);
});

test("a manager of the schema has no access", async ({ page }) => {
  await gql(
    page.request,
    `${route}api/graphql`,
    `mutation { signin(email: "${MANAGER}", password: "${PASSWORD}") { status } }`
  );
  await page.goto(`${route}${encodeURIComponent(SCHEMA)}`);
  await page.getByRole("button", { name: "More" }).click();
  await expect(page.getByRole("link", { name: "Settings" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Jobs & Scripts" })).toHaveCount(
    0
  );
  for (const tab of ["", "/scripts", "/jobs"]) {
    await page.goto(`${route}${TASKS_PATH}${tab}`);
    await expect(
      page.getByText("The requested page could not be found.")
    ).toBeVisible();
  }
});

test("signing out closes the page", async ({ page }) => {
  await openTasks(page);
  await expect(rowOf(page, SCRIPT)).toBeVisible();
  await signout(page);
  await expect(
    page.getByText("The requested page could not be found.")
  ).toBeVisible();
});
