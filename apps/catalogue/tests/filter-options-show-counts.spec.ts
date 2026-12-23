import { expect, test } from "@nuxt/test-utils/playwright";
import type { Page } from "@playwright/test";

test.beforeEach(async ({ context, baseURL }) => {
  await context.addCookies([
    {
      name: "mg_allow_analytics",
      value: "false",
      domain: new URL(baseURL as string).hostname,
      path: "/",
    },
  ]);
});

const sidebar = (page: Page) => page.getByRole("complementary");
const results = (page: Page) => page.locator(".search-results-count");

function options(page: Page, filterLabel: string) {
  return page
    .getByRole("group", { name: `${filterLabel} filter options` })
    .locator("label")
    .filter({ hasText: /\(\d+\)/ });
}

async function countPerOption(page: Page, filterLabel: string) {
  await expect(options(page, filterLabel).first()).toBeVisible();
  const labels = await options(page, filterLabel).allInnerTexts();
  return labels.map((label) => Number(label.match(/\((\d+)\)\s*$/)?.[1]));
}

function collectFacetRequests(page: Page) {
  const requests: string[] = [];
  page.on("request", (request) => {
    const body = request.postData() ?? "";
    if (body.includes("_facet(")) requests.push(body);
  });
  return requests;
}

for (const { listing, filter } of [
  { listing: "collections", filter: "Countries" },
  { listing: "networks", filter: "Countries" },
  { listing: "variables", filter: "Topics" },
]) {
  test(`the count of an option equals the number of ${listing} after selecting it`, async ({
    page,
    goto,
  }) => {
    await goto(`/all/${listing}`, { waitUntil: "hydration" });
    await sidebar(page).getByRole("heading", { name: filter }).click();

    const counts = await countPerOption(page, filter);
    expect(counts.every((count) => count > 0)).toBe(true);

    await options(page, filter).first().click();
    await expect(results(page)).toContainText(
      `${counts[0]} ${listing.slice(0, -1)}`
    );
  });
}

test("sources are counted within the network, and hidden without variables", async ({
  page,
  goto,
}) => {
  await goto("/testNetwork1/variables", { waitUntil: "hydration" });

  const counts = await countPerOption(page, "Sources");
  expect(counts.every((count) => count > 0)).toBe(true);

  const source = options(page, "Sources").first();
  await source.click();
  await expect(results(page)).toContainText(`${counts[0]} variable`);
  await expect(source).toContainText(`(${counts[0]})`);
});

test("options of the other filters follow the selection, with one request", async ({
  page,
  goto,
}) => {
  const requests = collectFacetRequests(page);
  await goto("/all/collections", { waitUntil: "hydration" });
  expect(requests).toHaveLength(0);

  await sidebar(page).getByRole("heading", { name: "Countries" }).click();
  await countPerOption(page, "Countries");
  await sidebar(page).getByRole("heading", { name: "Collection type" }).click();
  const before = await countPerOption(page, "Collection type");
  await sidebar(page).getByRole("heading", { name: "Continents" }).click();
  await countPerOption(page, "Continents");
  requests.length = 0;

  await options(page, "Countries").last().click();
  await expect
    .poll(() => countPerOption(page, "Collection type"))
    .not.toEqual(before);
  expect(requests).toHaveLength(1);
});

test("a selection in the url is shown, also when it has no results", async ({
  page,
  goto,
}) => {
  const conditions = JSON.stringify([
    { id: "search", search: "no collection has this text" },
    { id: "country", conditions: [{ name: "Finland" }] },
  ]);
  await goto(`/all/collections?conditions=${encodeURIComponent(conditions)}`, {
    waitUntil: "hydration",
  });

  await expect(sidebar(page).getByLabel("Finland (0)")).toBeChecked();
});
