import { test, expect } from "@playwright/test";
import playwrightConfig from "../../../../playwright.config";

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/tailwind-components/#/";

test.describe(
  "Form Interaction",
  {
    tag: "@tw-components @tw-forms @crossbrowser",
  },
  () => {
    test.beforeEach(async ({ page }) => {
      await page.goto(`${route}Form.story?schema=pet+store&table=Pet`);
    });

    test("it should update the model value when a field is filled out", async ({
      page,
    }) => {
      await page.getByLabel("name Required", { exact: true }).click();
      await page.getByLabel("name Required", { exact: true }).fill("test");
      await expect(
        page.getByLabel("name Required", { exact: true })
      ).toHaveValue("test");
    });
  }
);
