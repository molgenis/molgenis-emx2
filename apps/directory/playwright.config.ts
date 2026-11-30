import { defineConfig, devices, PlaywrightTestConfig } from "@playwright/test";

// The test-e2e-firefox CI job sets E2E_BROWSER=firefox; everything else runs in Chromium.
const browser = process.env.E2E_BROWSER === "firefox" ? "firefox" : "chromium";
const device =
  browser === "firefox"
    ? devices["Desktop Firefox"]
    : devices["Desktop Chrome"];

export default defineConfig<PlaywrightTestConfig>({
  testDir: "./tests",
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  maxFailures: process.env.CI ? 1 : 5,
  retries: process.env.CI ? 2 : 0,
  workers: process.env.CI ? 3 : undefined,
  reporter: process.env.CI
    ? [["list"], ["junit", { outputFile: "results.xml" }]]
    : "html",
  use: {
    baseURL: process.env.E2E_BASE_URL || "http://localhost:5173/", // change to specific http://localhost:*/, preview, etc.
    trace: "on-first-retry",
  },

  snapshotPathTemplate: "__screenshots__/{testFilePath}/{arg}{ext}",

  projects: [
    {
      name: browser,
      use: { ...device },
      testIgnore: "*/admin!*.spec.ts",
    },
    {
      name: browser,
      use: {
        ...device,
        storageState: "e2e/.auth/user.json",
      },
      testMatch: "*/admin!*.spec.ts",
    },
  ],
});
