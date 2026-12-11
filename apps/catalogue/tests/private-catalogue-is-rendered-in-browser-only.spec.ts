import { expect, test } from "@nuxt/test-utils/playwright";

const privateCatalogueURL =
  process.env.E2E_PRIVATE_CATALOGUE_URL || "http://localhost:3001/";

test("private catalogue page is rendered in the browser only", async ({
  page,
}) => {
  await page.context().addCookies([
    {
      name: "mg_allow_analytics",
      value: "false",
      url: privateCatalogueURL,
    },
  ]);
  const response = await page.goto(new URL("IPEC", privateCatalogueURL).href);
  expect(response?.status()).toBe(200);
  expect(response?.headers()["cache-control"]).toBe("private, no-store");
  const html = (await response?.text()) ?? "";
  expect(html).toContain('data-ssr="false"');
  expect(html).not.toContain("IPEC");
  await expect(page).toHaveURL(/\/welcome\?redirectTo=(%2F|\/)IPEC$/);
  await expect(
    page.getByRole("heading", { name: "Welcome", level: 1 })
  ).toBeVisible();
});

test("catalogue page is rendered on the server by default", async ({
  goto,
}) => {
  const response = await goto("/all", { waitUntil: "hydration" });
  expect(response?.headers()["cache-control"]).not.toBe("private, no-store");
  const html = (await response?.text()) ?? "";
  expect(html).toContain('data-ssr="true"');
});

test("catalogue landing page has no account menu by default", async ({
  page,
  goto,
}) => {
  await goto("/", { waitUntil: "hydration" });
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expect(page.getByRole("button", { name: "Account" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Signin" })).toHaveCount(0);
});
