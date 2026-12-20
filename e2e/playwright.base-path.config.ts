import { defineConfig, devices } from "@playwright/test";

export default defineConfig({
  testDir: "./base-path",
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  workers: 1,
  reporter: process.env.CI
    ? [
        ["list"],
        ["junit", { outputFile: "test-results/base-path/results.xml" }],
      ]
    : "list",
  outputDir: "test-results/base-path",
  use: { ...devices["Desktop Chrome"], trace: "on-first-retry" },
});
