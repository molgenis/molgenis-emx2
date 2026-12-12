import { describe, it, expect } from "vitest";
import { cellKey } from "../../../../app/utils/variableGrid/cellKey";

describe("cellKey", () => {
  it("is the JSON of the variable and collection event pair", () => {
    expect(cellKey({ variable: "a", collectionEvent: "b" })).toBe(
      '{"variable":"a","collectionEvent":"b"}'
    );
  });

  it("keeps pairs apart when names contain separators", () => {
    expect(cellKey({ variable: "a|b", collectionEvent: "c" })).not.toBe(
      cellKey({ variable: "a", collectionEvent: "b|c" })
    );
  });
});
