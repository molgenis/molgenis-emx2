import { describe, expect, it } from "vitest";
import {
  fieldTypes,
  isArrayLikeDetail,
  isReferenceType,
} from "../src/fieldHelpers";
import type { IColumn } from "../src/types";

const createColumn = (columnType?: string) =>
  ({ columnType } as unknown as IColumn);

describe("isArrayLikeDetail", () => {
  it("returns true for array-like column types", () => {
    expect(isArrayLikeDetail(createColumn("STRING_ARRAY"))).toBe(true);
    expect(isArrayLikeDetail(createColumn("INT_ARRAY"))).toBe(true);
    expect(isArrayLikeDetail(createColumn("MULTISELECT"))).toBe(true);
    expect(isArrayLikeDetail(createColumn("CHECKBOX"))).toBe(true);
  });

  it("returns false for non array-like column types", () => {
    expect(isArrayLikeDetail(createColumn("REF"))).toBe(false);
    expect(isArrayLikeDetail(createColumn(undefined))).toBe(false);
  });
});

describe("enum column types", () => {
  it("lists both enum types as field types", () => {
    expect(fieldTypes()).toEqual(
      expect.arrayContaining(["ENUM", "ENUM_ARRAY"])
    );
  });
});

describe("isReferenceType", () => {
  it("is true only for the types that point at rows of another table", () => {
    expect(fieldTypes().filter(isReferenceType).sort()).toEqual(
      [
        "CHECKBOX",
        "MULTISELECT",
        "RADIO",
        "REF",
        "REFBACK",
        "REF_ARRAY",
        "SELECT",
      ].sort()
    );
  });
});
