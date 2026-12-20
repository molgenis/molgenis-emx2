import { describe, expect, it } from "vitest";
import { pathAfterApi } from "../../server/routes/[schema]/api/[...]";

describe("pathAfterApi", () => {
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
    expect(pathAfterApi(requestPath)).toBe(expected);
  });
});
