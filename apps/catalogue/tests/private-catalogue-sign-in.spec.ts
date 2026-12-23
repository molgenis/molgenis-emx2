import { expect, test } from "@playwright/test";

const privateCatalogueURL =
  process.env.E2E_PRIVATE_CATALOGUE_URL || "http://localhost:3001/";

test.beforeEach(async ({ context }) => {
  await context.addCookies([
    {
      name: "mg_allow_analytics",
      value: "false",
      url: privateCatalogueURL,
    },
  ]);
});

test("signed out visitor of a private catalogue signs in, returns to the page and signs out", async ({
  page,
}) => {
  await page.goto(new URL("all/collections", privateCatalogueURL).href);
  await expect(page).toHaveURL(
    /\/welcome\?redirectTo=(%2F|\/)all(%2F|\/)collections$/
  );

  await page.getByRole("link").filter({ hasText: "Sign in" }).click();
  await expect(page).toHaveURL(
    /\/login\?redirectTo=(%2F|\/)all(%2F|\/)collections$/
  );
  await page.getByRole("textbox", { name: "Username" }).fill("admin");
  await page.getByRole("textbox", { name: "Password" }).fill("admin");
  await page.getByRole("button", { name: "Sign in" }).click();

  await expect(page).toHaveURL(
    new URL("all/collections", privateCatalogueURL).href
  );
  await page.getByRole("button", { name: "Account" }).first().click();
  await expect(page.getByText("Hi admin")).toBeVisible();

  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page).toHaveURL(new URL("welcome", privateCatalogueURL).href);
  await expect(
    page.getByRole("heading", { name: "Welcome", level: 1 })
  ).toBeVisible();
});
