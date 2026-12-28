import { expect, test } from "@playwright/test";
import playwrightConfig from "../../../playwright.config";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/tailwind-components/#/";

test("tabs can be selected by mouse and keyboard", async ({ page }) => {
  await page.goto(`${route}Tab.story`);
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
