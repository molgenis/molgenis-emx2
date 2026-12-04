import { describe, it, expect } from "vitest";
import { resolveSchema } from "./schema";

describe("resolveSchema", () => {
  it.each([
    ["/catalogue-demo/catalogue/all/studies", "catalogue-demo"],
    ["/other/catalogue/", "other"],
    ["/other", "other"],
  ])("SPA build reads the first path segment of %s", (pathname, expected) => {
    expect(resolveSchema(true, "from-config", pathname)).toEqual(expected);
  });

  it("SSR build reads the configured schema and ignores the path", () => {
    expect(resolveSchema(false, "from-config", "/other/catalogue/")).toEqual(
      "from-config"
    );
  });
});
