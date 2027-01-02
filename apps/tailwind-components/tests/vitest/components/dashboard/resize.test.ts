import { describe, expect, it } from "vitest";
import {
  layoutSize,
  snapLayout,
} from "../../../../app/components/dashboard/resize";
import type { GridSpec, IDashboardLayout } from "../../../../types/dashboard";

const grid: GridSpec = {
  columns: 3,
  columnWidth: 300,
  gap: 16,
  rowHeight: 176,
};
const at = (
  height: IDashboardLayout["height"],
  width: IDashboardLayout["width"]
) => ({
  height,
  width,
});

describe("layoutSize", () => {
  it("is the columns and rows with the gaps between them", () => {
    expect(layoutSize(at(4, 2), grid)).toEqual({
      width: 616,
      height: 752,
    });
    expect(layoutSize(at(1, 1), grid)).toEqual({
      width: 300,
      height: 176,
    });
  });

  it("shrinks a width to the columns the grid has", () => {
    expect(layoutSize(at(2, 3), { ...grid, columns: 2 }).width).toBe(616);
  });
});

describe("snapLayout", () => {
  it.each([
    ["no move", at(4, 1), 0, 0, at(4, 1)],
    ["a little right and down stays", at(2, 1), 40, 30, at(2, 1)],
    ["past the middle of the next column", at(2, 1), 170, 0, at(2, 2)],
    ["a long way right is capped at 3", at(2, 1), 5000, 0, at(2, 3)],
    ["left shrinks to 1", at(2, 3), -5000, 0, at(2, 1)],
    ["down from 1 row to 2", at(1, 1), 0, 190, at(2, 1)],
    ["down from 2 rows to 3", at(2, 1), 0, 190, at(3, 1)],
    ["down from 3 rows to 4", at(3, 1), 0, 200, at(4, 1)],
    ["a small move down keeps 3 rows", at(3, 1), 0, 40, at(3, 1)],
    ["up from 4 rows to 2", at(4, 1), 0, -380, at(2, 1)],
    ["up to 1 row", at(4, 1), 0, -9999, at(1, 1)],
    ["down past 4 rows stays at 4", at(4, 1), 0, 9999, at(4, 1)],
  ])("%s", (_, start, dx, dy, expected) => {
    expect(snapLayout(start, dx, dy, grid)).toEqual(expected);
  });

  it("caps the width at the columns the grid has", () => {
    expect(snapLayout(at(2, 1), 5000, 0, { ...grid, columns: 2 })).toEqual(
      at(2, 2)
    );
  });

  it("starts from the shrunken width when the panel is wider than the grid", () => {
    expect(snapLayout(at(2, 3), 0, 0, { ...grid, columns: 1 })).toEqual(
      at(2, 1)
    );
  });
});
