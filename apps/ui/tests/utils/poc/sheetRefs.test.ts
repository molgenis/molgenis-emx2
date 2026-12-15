import { describe, expect, it } from "vitest";
import {
  byRelevance,
  joinRefs,
  splitRefs,
} from "../../../app/util/poc/sheetRefs";
import { parseCell } from "../../../app/util/poc/sheetCells";
import type { ISheetColumn } from "../../../app/util/poc/sheetColumns";

describe("sheetRefs", () => {
  it("splits a cell with more than one reference on ; or , or a new line", () => {
    expect(splitRefs("Case1C; Case2F")).toEqual(["Case1C", "Case2F"]);
    expect(splitRefs("case1c, Case2F")).toEqual(["case1c", "Case2F"]);
    expect(splitRefs("Liver, left lobe; Lung")).toEqual([
      "Liver, left lobe",
      "Lung",
    ]);
    expect(splitRefs("A\nB")).toEqual(["A", "B"]);
    expect(joinRefs(["A", "B"])).toBe("A; B");
  });

  it("puts exact matches first, then words that start with the search", () => {
    const options = [
      "Peripheral Blood",
      "Blood Sample",
      "Bloodless",
      "Blood",
    ].map((label) => ({
      key: label,
      label,
    }));
    expect(byRelevance(options, "blood").map((option) => option.label)).toEqual(
      ["Blood", "Blood Sample", "Bloodless", "Peripheral Blood"]
    );
  });

  it("turns a cell with references into key objects", () => {
    const column = { kind: "refs", refKeyId: "id" } as ISheetColumn;
    expect(parseCell(column, "Case1C; Case2F")).toEqual({
      value: [{ id: "Case1C" }, { id: "Case2F" }],
    });
  });
});
