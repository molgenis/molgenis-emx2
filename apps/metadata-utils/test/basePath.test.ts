import { afterEach, describe, expect, it, vi } from "vitest";
import {
  fillInBasePath,
  getBasePath,
  getSchemaSegment,
  withBasePath,
  withoutBasePath,
} from "../src/basePath";

function stubBasePath(basePath: string | undefined) {
  vi.stubGlobal("window", { MOLGENIS_BASE_PATH: basePath });
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("getBasePath", () => {
  it.each([
    ["a path with two parts", "/a/b", "/a/b"],
    ["the root", "", ""],
    ["an absent value", undefined, ""],
  ])("returns the value for %s", (_name, value, expected) => {
    stubBasePath(value);
    expect(getBasePath()).toBe(expected);
  });

  it("ignores a page element with the id MOLGENIS_BASE_PATH", () => {
    vi.stubGlobal("window", {
      MOLGENIS_BASE_PATH: { toString: () => "https://example.org" },
    });
    expect(getBasePath()).toBe("");
  });

  it("returns an empty string without a window", () => {
    vi.stubGlobal("window", undefined);
    expect(getBasePath()).toBe("");
  });
});

describe("withBasePath", () => {
  it.each([
    ["a path with two parts", "/a/b", "/api/graphql", "/a/b/api/graphql"],
    ["the root", "", "/api/graphql", "/api/graphql"],
    ["an absent value", undefined, "/api/graphql", "/api/graphql"],
    ["a path with two parts, the site root", "/a/b", "/", "/a/b/"],
  ])("puts the base path before a root URL, %s", (_n, base, url, expected) => {
    stubBasePath(base);
    expect(withBasePath(url)).toBe(expected);
  });

  it.each([
    "graphql",
    "../api/graphql",
    "https://example.org/x",
    "//example.org/x",
    "#/admin",
    "",
  ])("leaves %j as it is, because it is not a root URL of this site", (url) => {
    stubBasePath("/a/b");
    expect(withBasePath(url)).toBe(url);
  });

  it("returns the URL without a window", () => {
    vi.stubGlobal("window", undefined);
    expect(withBasePath("/api/graphql")).toBe("/api/graphql");
  });
});

describe("withoutBasePath", () => {
  it.each([
    ["/a/b/pet%20store/tables/", "/pet%20store/tables/"],
    ["/a/b/apps/tables", "/apps/tables"],
    ["/a/b/", "/"],
    ["/a/b", "/"],
    ["/a/bc/pet", "/a/bc/pet"],
    ["/pet/tables/", "/pet/tables/"],
  ])("with a path of two parts, %s gives %s", (pathname, expected) => {
    stubBasePath("/a/b");
    expect(withoutBasePath(pathname)).toBe(expected);
  });

  it("changes nothing without a window", () => {
    vi.stubGlobal("window", undefined);
    expect(withoutBasePath("/pet/tables/")).toBe("/pet/tables/");
  });
});

describe("getSchemaSegment", () => {
  it.each([
    ["/a/b/pet%20store/tables/", "pet%20store"],
    ["/a/b/pet/tables", "pet"],
    ["/a/b/pet", "pet"],
    ["/a/b/", ""],
    ["/a/b", ""],
  ])("with a path of two parts, %s gives %j", (pathname, expected) => {
    stubBasePath("/a/b");
    expect(getSchemaSegment(pathname)).toBe(expected);
  });

  it("takes the first part without a window", () => {
    vi.stubGlobal("window", undefined);
    expect(getSchemaSegment("/pet/tables/")).toBe("pet");
  });
});

describe("fillInBasePath", () => {
  it.each([
    [
      "a path with two parts",
      "/a/b",
      "{basePath}/apps/central/",
      "/a/b/apps/central/",
    ],
    ["the root", "", "{basePath}/apps/central/", "/apps/central/"],
    [
      "an absent value",
      undefined,
      "{basePath}/apps/central/",
      "/apps/central/",
    ],
    ["a plain slash link", "/a/b", "/other-app/", "/other-app/"],
    ["a relative link", "/a/b", "tables", "tables"],
    ["a full URL", "/a/b", "https://example.org/x", "https://example.org/x"],
  ])("with %s, %s gives %s", (_name, base, link, expected) => {
    stubBasePath(base);
    expect(fillInBasePath(link)).toBe(expected);
  });

  it("removes the placeholder without a window", () => {
    vi.stubGlobal("window", undefined);
    expect(fillInBasePath("{basePath}/apps/central/")).toBe("/apps/central/");
  });
});
