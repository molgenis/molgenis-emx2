import { defineConfig, devices } from "@playwright/test";
import type { ConfigOptions } from "@nuxt/test-utils/playwright";

// The test-e2e-firefox CI job sets E2E_BROWSER=firefox; everything else runs in Chromium.
const browser = process.env.E2E_BROWSER === "firefox" ? "firefox" : "chromium";
const device =
  browser === "firefox"
    ? devices["Desktop Firefox"]
    : devices["Desktop Chrome"];

export default defineConfig<ConfigOptions>({
  testDir: "./tests/e2e",
  maxFailures: process.env.CI ? 1 : 5,
  /* Run tests in files in parallel */
  fullyParallel: true,
  /* Fail the build on CI if you accidentally left test.only in the source code. */
  forbidOnly: !!process.env.CI,
  /* Retry on CI only */
  retries: process.env.CI ? 2 : 2,
  workers: process.env.CI ? 3 : undefined,
  /* Reporter to use. See https://playwright.dev/docs/test-reporters */
  reporter: process.env.CI
    ? [["list"], ["junit", { outputFile: "test-results/results.xml" }]]
    : "html",
  /* Shared settings for all the projects below. See https://playwright.dev/docs/api/class-testoptions. */
  use: {
    /* Base URL to use in actions like `await page.goto('/')`. */
    baseURL: process.env.E2E_BASE_URL || "http://localhost:3000/", // change to specific http://localhost:*/, preview, etc.

    /* Collect trace when retrying the failed test. See https://playwright.dev/docs/trace-viewer */
    trace: "on-first-retry",
    nuxt: {
      // @ts-ignore
      host: process.env.E2E_BASE_URL || "http://localhost:3000/",
      build: false,
    },
  },

  snapshotPathTemplate: "__screenshots__/{testFilePath}/{arg}{ext}",

  /* Configure projects for major browsers */
  projects: [
    {
      name: "auth.setup",
      use: { ...device },
      testMatch: /auth\.setup\.ts/, // <-- only runs this file
    },
    {
      name: browser,
      use: {
        ...device,
      },
      testIgnore: /admin\..*\.spec\.ts/,
      testMatch: "*/*.spec.ts",
    },
    {
      name: `${browser}-admin`,
      use: {
        ...device,
        storageState: "playwright/.auth/user.json",
      },
      testMatch: /admin\..*\.spec\.ts/,
      dependencies: ["auth.setup"],
    },
  ],
});
