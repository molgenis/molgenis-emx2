import { describe, expect, it } from "vitest";
import { pathAfterApi } from "../../server/utils/pathAfterApi";

describe("pathAfterApi for a request to a schema", () => {
  it.each([
    ["/vcfdemo/api/csv", "csv"],
    [
      "/vcfdemo/api/beacon/individuals?filters=ICD10%3AG30",
      "beacon/individuals?filters=ICD10%3AG30",
    ],
    ["/pet%20store/api/beacon/individuals", "beacon/individuals"],
    ["/api/api/beacon/individuals?x=1", "beacon/individuals?x=1"],
    ["/vcfdemo/api/csv/settings?a=/api/b", "csv/settings?a=/api/b"],
  ])("sends %s on as %s", (requestPath, expected) => {
    expect(pathAfterApi(requestPath, 1)).toBe(expected);
  });
});

describe("pathAfterApi for a request without a schema", () => {
  it.each([
    ["/api/graphql", "graphql"],
    ["/api/beacon/map", "beacon/map"],
    ["/api/beacon/filtering_terms?x=/api/y", "beacon/filtering_terms?x=/api/y"],
  ])("sends %s on as %s", (requestPath, expected) => {
    expect(pathAfterApi(requestPath, 0)).toBe(expected);
  });
});

describe("pathAfterApi with a parent segment", () => {
  it.each([
    ["/vcfdemo/api/../../api/beacon/map", 1],
    ["/vcfdemo/api/%2e%2e/%2e%2e/api/beacon/map", 1],
    ["/vcfdemo/api/%2E%2e/x", 1],
    ["/vcfdemo/api/beacon/..", 1],
    ["/vcfdemo/api/beacon/%2e%2e%2fmap", 1],
    ["/vcfdemo/api/beacon/%zz", 1],
    ["/api/../admin", 0],
    ["/api/%2e%2e/admin", 0],
  ])("refuses %s with status 400", (requestPath, before) => {
    let refusal: { statusCode?: number } | undefined;
    try {
      pathAfterApi(requestPath, before);
    } catch (thrown) {
      refusal = thrown as { statusCode?: number };
    }
    expect(refusal?.statusCode).toBe(400);
  });

  it("allows dots in a name", () => {
    expect(pathAfterApi("/vcfdemo/api/file..csv/a.b", 1)).toBe("file..csv/a.b");
  });

  it("does not refuse a parent segment in the query", () => {
    expect(pathAfterApi("/vcfdemo/api/csv?path=../x", 1)).toBe("csv?path=../x");
  });
});
