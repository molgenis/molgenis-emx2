import { describe, expect, it } from "vitest";
import { dropTarget, type IPanelRect } from "../../../../app/utils/cube/drag";

const grid = { left: 0, top: 0, right: 916, bottom: 1000 };
const rect = (
  id: string,
  left: number,
  top: number,
  width = 300,
  height = 176
): IPanelRect => ({ id, left, top, width, height });
const row = [rect("a", 0, 0), rect("b", 316, 0), rect("c", 632, 0)];
const wide = [rect("a", 0, 0, 916), rect("b", 0, 192, 916)];
const target = (rects: IPanelRect[], dragged: string, x: number, y: number) =>
  dropTarget(rects, dragged, x, y, grid, 16);

describe("dropTarget", () => {
  it.each([
    ["the left half of a panel puts the panel before it", "c", 100, 50, 0],
    ["the right half puts it after", "c", 200, 50, 1],
    ["the right half of a middle panel", "a", 600, 50, 1],
    ["the right half of the last other panel is the end", "a", 800, 50, 2],
  ])("%s", (_, dragged, x, y, index) => {
    expect(target(row, dragged, x, y)?.index).toBe(index);
  });

  it("keeps the order when the pointer is over the dragged panel itself", () => {
    expect(target(row, "b", 400, 50)).toMatchObject({
      index: 1,
      left: 316,
      top: 0,
    });
  });

  it("splits a full-width panel by its top and bottom half", () => {
    expect(target(wide, "b", 400, 20)?.index).toBe(0);
    expect(target(wide, "b", 400, 150)?.index).toBe(1);
  });

  it("puts the landing at the top left of the panel that moves along", () => {
    expect(target(row, "c", 330, 50)).toMatchObject({
      index: 1,
      left: 316,
      top: 0,
    });
  });

  it("goes to the end below the last panel when the pointer is in the empty grid area", () => {
    expect(target(row, "a", 100, 600)).toEqual({
      index: 2,
      left: 0,
      top: 192,
    });
  });

  it("goes before the next panel in reading order when the pointer is in a gap", () => {
    expect(target(row, "c", 308, 50)?.index).toBe(1);
  });

  it("is null outside the grid, which cancels the drag", () => {
    expect(target(row, "a", 1200, 50)).toBeNull();
    expect(target(row, "a", 100, -40)).toBeNull();
  });
});
