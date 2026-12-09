import { describe, expect, test } from "vitest";
import { faviconForTheme } from "../../../app/utils/favicon";

describe("faviconForTheme", () => {
  test("returns the favicon of the theme", () => {
    expect(faviconForTheme("umcg")).toMatch(/umcg.*\.ico$/);
  });

  test("falls back to the molgenis favicon for a theme without one", () => {
    expect(faviconForTheme("dark")).toMatch(/molgenis.*\.ico$/);
  });

  test("falls back to the molgenis favicon when no theme is set", () => {
    expect(faviconForTheme("")).toMatch(/molgenis.*\.ico$/);
  });
});
