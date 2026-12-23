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

test("filter should remain active after page (pagination) change ", async ({
  page,
  goto,
}) => {
  await goto("/all/collections", {
    waitUntil: "hydration",
  });
  const main = page.getByRole("main");
  const count = async () =>
    Number((await main.textContent())?.match(/(\d+) collections/)?.[1]);

  await expect(main).toContainText(/\d+ collections/);
  const unfiltered = await count();
  await page.getByPlaceholder("Type to search..").click();
  await page.getByPlaceholder("Type to search..").fill("life");
  await expect.poll(count).toBeLessThan(unfiltered);
  const filtered = await count();
  expect(filtered).toBeGreaterThan(10);
  await page.locator("a").filter({ hasText: "Go to page 2" }).click();
  await expect(main).toContainText("Search in collections: life");
  await expect.poll(count).toBe(filtered);
});
