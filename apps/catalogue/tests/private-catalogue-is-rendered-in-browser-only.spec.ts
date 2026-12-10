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

test("private catalogue page is rendered in the browser only", async ({
  page,
  goto,
}) => {
  const response = await goto("/IPEC", { waitUntil: "hydration" });
  expect(response?.status()).toBe(200);
  expect(response?.headers()["cache-control"]).toBe("private, no-store");
  const html = (await response?.text()) ?? "";
  expect(html).toContain('data-ssr="false"');
  expect(html).not.toContain("IPEC");
  await expect(page.getByRole("main")).toContainText("IPEC");
});

test("public catalogue page is rendered on the server", async ({ goto }) => {
  const response = await goto("/all", { waitUntil: "hydration" });
  expect(response?.headers()["cache-control"]).not.toBe("private, no-store");
  const html = (await response?.text()) ?? "";
  expect(html).toContain('data-ssr="true"');
});
