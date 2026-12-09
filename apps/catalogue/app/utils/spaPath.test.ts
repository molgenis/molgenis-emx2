import { describe, expect, test } from "vitest";
import { parseSpaPath } from "./spaPath";

describe("parseSpaPath", () => {
  test("reads the schema and base path in front of a route", () => {
    expect(parseSpaPath("/myCatalogue/catalogue/all/collections")).toEqual({
      basePath: "/myCatalogue/catalogue/",
      schema: "myCatalogue",
    });
  });

  test("reads the schema without a trailing slash", () => {
    expect(parseSpaPath("/myCatalogue/catalogue")).toEqual({
      basePath: "/myCatalogue/catalogue/",
      schema: "myCatalogue",
    });
  });

  test("decodes the schema name but keeps the base path as in the url", () => {
    expect(parseSpaPath("/my%20catalogue/catalogue/")).toEqual({
      basePath: "/my%20catalogue/catalogue/",
      schema: "my catalogue",
    });
  });

  test("has a base path but no schema when served from the apps folder", () => {
    expect(parseSpaPath("/apps/catalogue/all")).toEqual({
      basePath: "/apps/catalogue/",
      schema: null,
    });
  });

  test("is null on a path of another app", () => {
    expect(parseSpaPath("/myCatalogue/tables/")).toBeNull();
  });

  test("is null on the root path", () => {
    expect(parseSpaPath("/")).toBeNull();
  });
});
