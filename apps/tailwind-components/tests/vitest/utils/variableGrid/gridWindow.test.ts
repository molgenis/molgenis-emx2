import { describe, expect, it } from "vitest";
import type { ITopic } from "../../../../types/variableGrid";
import {
  ROW_HEIGHT,
  bandLabel,
  scrollTopFor,
  windowOf,
} from "../../../../app/utils/variableGrid/gridWindow";
import type { TableRow } from "../../../../app/utils/variableGrid/tableRows";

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

describe("bandLabel", () => {
  const topics: ITopic[] = [
    { name: "Health" },
    { name: "Heart", parent: { name: "Health" } },
  ];
  const variable = (set?: string): TableRow => ({
    kind: "variable",
    topic: "Heart",
    depth: 2,
    variable: {
      table: { name: "T" },
      name: "bp",
      ...(set ? { variableSet: { name: set } } : {}),
    },
  });
  it("names the topic path and the set of the top row", () => {
    expect(bandLabel(variable("Pressure"), topics)).toBe(
      "Health › Heart · Pressure"
    );
    expect(bandLabel(variable(), topics)).toBe("Health › Heart");
  });
  it("names a heading row by its own topic or set", () => {
    expect(
      bandLabel(
        { kind: "topic", topic: "Health", depth: 0, collapsed: false },
        topics
      )
    ).toBe("Health");
    expect(
      bandLabel(
        { kind: "set", set: "S", topic: "Heart", depth: 2, collapsed: false },
        topics
      )
    ).toBe("Health › Heart · S");
  });
  it("is empty for no row or a row without a topic", () => {
    expect(bandLabel(undefined, topics)).toBe("");
    expect(
      bandLabel(
        { ...(variable() as object), topic: undefined } as TableRow,
        topics
      )
    ).toBe("");
  });
});
