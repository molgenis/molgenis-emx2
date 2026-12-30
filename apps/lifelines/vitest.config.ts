import { defineVitestConfig } from "@nuxt/test-utils/config";

export default defineVitestConfig({
  test: {
    setupFiles: ["../tailwind-components/tests/vitest/setup.ts"],
    hookTimeout: 20000,
    environment: "nuxt",
    include: ["tests/vitest/**/*.test.ts"],
  },
});
