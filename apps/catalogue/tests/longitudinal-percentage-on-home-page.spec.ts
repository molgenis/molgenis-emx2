import { expect, test } from "@nuxt/test-utils/playwright";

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

// From data/_demodata/applications/datacatalogue: rows of Collections.csv with design Longitudinal, of all rows.
const percentages = [
  { catalogue: "all", percentage: 38 },
  { catalogue: "testNetworkofNetworks", percentage: 25 },
  { catalogue: "UMCG", percentage: 29 },
];

for (const { catalogue, percentage } of percentages) {
  test(`${catalogue} shows ${percentage}% longitudinal collections`, async ({
    page,
    goto,
  }) => {
    await goto(`/${catalogue}`, { waitUntil: "hydration" });
    await expect(
      page.getByText(`Longitudinal ${percentage}%`, { exact: true })
    ).toBeVisible();
  });
}

test("a catalogue without collections shows no percentage", async ({
  page,
  goto,
}) => {
  await goto("/FORCE-NEN collections", { waitUntil: "hydration" });
  await expect(
    page.getByRole("heading", { level: 1, name: "FORCE-NEN collections" })
  ).toBeVisible();
  await expect(page.getByText(/Longitudinal \d*(NaN)?%/)).toHaveCount(0);
});
