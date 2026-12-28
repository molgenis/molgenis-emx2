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

test("admin sections can be switched by mouse and keyboard", async ({
  page,
}) => {
  await page.goto(`${route}admin`);
  const tablist = page.getByRole("tablist", { name: "Admin sections" });
  const users = tablist.getByRole("tab", { name: "Users" });
  const roles = tablist.getByRole("tab", { name: "Roles" });
  const settings = tablist.getByRole("tab", { name: "Settings" });
  await expect(users).toHaveAttribute("aria-selected", "true");

  await roles.click();
  await expect(page).toHaveURL(/\/admin\/roles$/);
  await expect(roles).toHaveAttribute("aria-selected", "true");
  await expect(page.getByRole("tabpanel", { name: "Roles" })).toContainText(
    "Role management"
  );

  await roles.press("ArrowRight");
  await expect(page).toHaveURL(/\/admin\/settings$/);
  await expect(settings).toBeFocused();
  await expect(settings).toHaveAttribute("aria-selected", "true");

  await page.goBack();
  await expect(roles).toHaveAttribute("aria-selected", "true");
});
