import { expect, test } from "@nuxt/test-utils/playwright";

test("testUMC shows its Databanks card with the count of 2", async ({
  page,
  context,
  baseURL,
  goto,
}) => {
  await context.addCookies([
    {
      name: "mg_allow_analytics",
      value: "false",
      domain: new URL(baseURL as string).hostname,
      path: "/",
    },
  ]);
  await goto("/testUMC", { waitUntil: "hydration" });
  const card = page.locator("div.flex-row", {
    has: page.getByRole("heading", { name: "Databanks" }),
  });
  await expect(card.getByText("2", { exact: true })).toBeVisible();
});
