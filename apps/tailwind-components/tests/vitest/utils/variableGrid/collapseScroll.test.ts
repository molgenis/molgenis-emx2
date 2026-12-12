import { describe, it, expect } from "vitest";
import { collapseScrollTarget } from "../../../../app/utils/variableGrid/collapseScroll";

const ROW = 48;
describe("collapseScrollTarget", () => {
  it.each([
    [
      "a stuck heading goes to its stuck place under the header",
      { rows: 100, heading: 40, depth: 1, scrollTop: 40 * ROW + 500 },
      39 * ROW,
    ],
    [
      "a main heading takes the top place",
      { rows: 100, heading: 40, depth: 0, scrollTop: 40 * ROW + 500 },
      40 * ROW,
    ],
    [
      "a heading still in view stays where it is",
      { rows: 100, heading: 40, depth: 1, scrollTop: 40 * ROW - 200 },
      40 * ROW - 200,
    ],
    [
      "a page that got shorter pulls the scroll back to its end",
      { rows: 10, heading: 9, depth: 0, scrollTop: 5000 },
      10 * ROW - 400,
    ],
    [
      "a page shorter than the screen scrolls to the top",
      { rows: 3, heading: 0, depth: 0, scrollTop: 900 },
      0,
    ],
  ])("%s", (_case, input, expected) => {
    expect(
      collapseScrollTarget({ ...input, viewport: 400, rowHeight: ROW })
    ).toBe(expected);
  });
});
