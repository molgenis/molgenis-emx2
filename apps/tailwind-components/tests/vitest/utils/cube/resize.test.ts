import { describe, expect, it } from "vitest";
import { layoutSize, snapLayout } from "../../../../app/utils/cube/resize";
import type { GridSpec, ICubeLayout } from "../../../../types/cube";

const grid: GridSpec = {
  columns: 3,
  columnWidth: 300,
  gap: 16,
  rowHeight: 176,
};
const at = (height: ICubeLayout["height"], width: ICubeLayout["width"]) => ({
  height,
  width,
});

describe("layoutSize", () => {
  it("is the columns and rows with the gaps between them", () => {
    expect(layoutSize(at("full", 2), grid)).toEqual({
      width: 616,
      height: 752,
    });
    expect(layoutSize(at("quarter", 1), grid)).toEqual({
      width: 300,
      height: 176,
    });
  });

  it("shrinks a width to the columns the grid has", () => {
    expect(layoutSize(at("half", 3), { ...grid, columns: 2 }).width).toBe(616);
  });
});

describe("snapLayout", () => {
  it.each([
    ["no move", at("full", 1), 0, 0, at("full", 1)],
    ["a little right and down stays", at("half", 1), 40, 30, at("half", 1)],
    [
      "past the middle of the next column",
      at("half", 1),
      170,
      0,
      at("half", 2),
    ],
    ["a long way right is capped at 3", at("half", 1), 5000, 0, at("half", 3)],
    ["left shrinks to 1", at("half", 3), -5000, 0, at("half", 1)],
    ["down from quarter to half", at("quarter", 1), 0, 190, at("half", 1)],
    [
      "down from half skips to full, there is no 3 rows",
      at("half", 1),
      0,
      300,
      at("full", 1),
    ],
    ["up from full to half", at("full", 1), 0, -380, at("half", 1)],
    ["up to quarter", at("full", 1), 0, -9999, at("quarter", 1)],
  ])("%s", (_, start, dx, dy, expected) => {
    expect(snapLayout(start, dx, dy, grid)).toEqual(expected);
  });

  it("caps the width at the columns the grid has", () => {
    expect(snapLayout(at("half", 1), 5000, 0, { ...grid, columns: 2 })).toEqual(
      at("half", 2)
    );
  });

  it("starts from the shrunken width when the panel is wider than the grid", () => {
    expect(snapLayout(at("half", 3), 0, 0, { ...grid, columns: 1 })).toEqual(
      at("half", 1)
    );
  });
});
