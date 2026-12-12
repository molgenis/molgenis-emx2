import { describe, expect, it } from "vitest";
import {
  ROW_HEIGHT,
  scrollTopFor,
  windowOf,
} from "../../../../app/utils/variableGrid/gridWindow";

describe("windowOf", () => {
  it.each([
    [0, 480, 1000, 0, 18],
    [ROW_HEIGHT * 500, 480, 1000, 492, 518],
    [ROW_HEIGHT * 995, 480, 1000, 987, 1000],
    [0, 480, 3, 0, 3],
  ])("scrollTop %s, viewport %s, %s rows gives %s to %s", (s, vh, n, a, b) => {
    expect(windowOf(s, vh, n)).toEqual({ start: a, end: b });
  });
});

describe("scrollTopFor", () => {
  const vh = 480;
  const header = 80;
  it.each([
    [
      "above the view scrolls up to the row",
      ROW_HEIGHT * 50,
      10,
      ROW_HEIGHT * 10,
    ],
    [
      "below the view scrolls down so the row ends at the bottom",
      0,
      40,
      ROW_HEIGHT * 41 - (vh - header),
    ],
    ["inside the view stays", ROW_HEIGHT * 10, 12, ROW_HEIGHT * 10],
  ])("%s", (_, scrollTop, row, expected) => {
    expect(scrollTopFor(row, scrollTop, vh, header)).toBe(expected);
  });
});
