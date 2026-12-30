import { test, expect } from "@playwright/test";
import playwrightConfig from "../../playwright.config";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/ui/";

test.beforeEach(async ({ page }) => {
  await page.goto(`${route}pet%20store/Pet`);
  if (await page.getByRole("button", { name: "Signin" })) {
    await page.getByRole("button", { name: "Signin" }).click();
    await page.getByRole("textbox", { name: "Username" }).click();
    await page.getByRole("textbox", { name: "Username" }).fill("admin");
    await page.getByRole("textbox", { name: "Username" }).press("Tab");
    await page.getByRole("textbox", { name: "Password" }).fill("admin");
    await page.getByRole("button", { name: "Sign in" }).click();
  }

  await expect(page.getByRole("button", { name: "Account" })).toBeVisible();
});

test.afterEach(async ({ page }) => {
  await page.getByRole("button", { name: "Account" }).click();
  await page.getByRole("button", { name: "Sign out" }).click();
});

test("test admin page is shown after login and page refresh", async ({
  page,
}) => {
  await page.goto(`${route}admin`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText(
    "Admin Tools"
  );
});

test("admin sections are links to their own page", async ({ page }) => {
  await page.goto(`${route}admin`);
  const navigation = page.getByRole("navigation", { name: "Admin sections" });
  const users = navigation.getByRole("link", { name: "Users" });
  const roles = navigation.getByRole("link", { name: "Roles" });
  const settings = navigation.getByRole("link", { name: "Settings" });
  await expect(users).toHaveAttribute("aria-current", "page");

  await roles.click();
  await expect(page).toHaveURL(/\/admin\/roles$/);
  await expect(roles).toHaveAttribute("aria-current", "page");
  await expect(users).not.toHaveAttribute("aria-current");
  await expect(
    page.getByRole("heading", { name: "Role management" })
  ).toBeVisible();

  await roles.press("Tab");
  await expect(settings).toBeFocused();
  await settings.press("Enter");
  await expect(page).toHaveURL(/\/admin\/settings$/);
  await expect(settings).toHaveAttribute("aria-current", "page");

  await page.goBack();
  await expect(roles).toHaveAttribute("aria-current", "page");
});
