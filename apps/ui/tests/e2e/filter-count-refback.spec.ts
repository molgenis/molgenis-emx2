import { test, expect } from "@playwright/test";
import playwrightConfig from "../../playwright.config";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? ""
  : "/apps/ui/";

// From data/_demodata/applications/datacatalogue: 'data resources' of the network in Catalogues.csv or Networks.csv.
const networks = ["ATHLETE (12)", "OOM (19)", "testNetwork1 (8)", "IPEC (1)"];

test("a filter on a refback counts each collection once per network", async ({
  page,
}) => {
  await page.goto(
    `${route}catalogue-demo/Collections?mg_filters=partOfNetworks`
  );

  const filter = page.locator("#filter-section-partOfNetworks");
  for (const network of networks) {
    await expect(filter.getByText(network, { exact: true })).toBeVisible();
  }
});
