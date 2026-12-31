import { expect, test } from "@playwright/test";
import playwrightConfig from "../../../playwright.config";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/tailwind-components/#/";

test("tabs can be selected by mouse and keyboard", async ({ page }) => {
  await page.goto(`${route}Tabs.story`);
  const tablist = page.getByRole("tablist", { name: "Collection details" });
  const overview = tablist.getByRole("tab", { name: "Overview" });
  const variables = tablist.getByRole("tab", { name: "Variables" });
  const publications = tablist.getByRole("tab", { name: "Publications" });

  await expect(async () => {
    await variables.click();
    await expect(variables).toHaveAttribute("aria-selected", "true", {
      timeout: 500,
    });
  }).toPass();
  await expect(overview).toHaveAttribute("aria-selected", "false");
  await expect(overview).toHaveAttribute("tabindex", "-1");
  await expect(page.getByRole("tabpanel", { name: "Variables" })).toBeVisible();

  await variables.press("ArrowRight");
  await expect(publications).toBeFocused();
  await expect(publications).toHaveAttribute("aria-selected", "true");

  await publications.press("ArrowRight");
  await expect(overview).toBeFocused();
  await expect(overview).toHaveAttribute("aria-selected", "true");

  await overview.press("End");
  await expect(publications).toBeFocused();
});

test("browser shortcuts with an arrow key do not switch tabs", async ({
  page,
}) => {
  await page.goto(`${route}Tabs.story`);
  const tablist = page.getByRole("tablist", { name: "Collection details" });
  const overview = tablist.getByRole("tab", { name: "Overview" });
  const variables = tablist.getByRole("tab", { name: "Variables" });

  await expect(async () => {
    await variables.click();
    await expect(variables).toHaveAttribute("aria-selected", "true", {
      timeout: 500,
    });
  }).toPass();

  for (const modifier of ["altKey", "ctrlKey", "metaKey"]) {
    await variables.dispatchEvent("keydown", {
      key: "ArrowLeft",
      [modifier]: true,
    });
    await expect(variables).toHaveAttribute("aria-selected", "true");
  }
  await variables.dispatchEvent("keydown", { key: "ArrowLeft" });
  await expect(overview).toHaveAttribute("aria-selected", "true");
});

test("tabs with a link render as navigation", async ({ page }) => {
  await page.goto(`${route}Tabs.story`);
  const navigation = page.getByRole("navigation", { name: "Example pages" });
  await expect(navigation.getByRole("tab")).toHaveCount(0);
  await expect(
    navigation.getByRole("link", { name: "Tabs", exact: true })
  ).toHaveAttribute("aria-current", "page");

  await navigation.getByRole("link", { name: "Button", exact: true }).click();
  await expect(page).toHaveURL(/Button\.story$/);
});
