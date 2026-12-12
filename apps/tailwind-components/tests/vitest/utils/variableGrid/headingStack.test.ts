import { describe, it, expect } from "vitest";
import { headingStack } from "../../../../app/utils/variableGrid/headingStack";
import type { TableRow } from "../../../../app/utils/variableGrid/tableRows";

const heading = (topic: string, depth: number): TableRow => ({
  kind: "topic",
  topic,
  depth,
  collapsed: false,
});
const variable = (name: string, topic: string, depth: number): TableRow => ({
  kind: "variable",
  variable: { table: { name: "T" }, name },
  topic,
  depth,
});
const rows: TableRow[] = [
  heading("A", 0),
  heading("A1", 1),
  variable("v1", "A1", 2),
  variable("v2", "A1", 2),
  heading("A2", 1),
  variable("v3", "A2", 2),
  heading("B", 0),
  heading("B1", 1),
  variable("v4", "B1", 2),
];

describe("headingStack", () => {
  it.each([
    ["at the top", 0, ["A", "A1"]],
    ["on the first variables", 96, ["A", "A1"]],
    ["one pixel before the next subtopic sticks", 143, ["A", "A1"]],
    ["when the next subtopic reaches its stuck place", 144, ["A", "A2"]],
    ["while the next main topic is not stuck yet", 240, ["A", "A2"]],
    [
      "when the next main topic sticks, with its first subtopic",
      288,
      ["B", "B1"],
    ],
    ["past the end", 5000, ["B", "B1"]],
  ])("%s (scroll %i)", (_case, scrollTop, expected) => {
    expect(headingStack(rows, scrollTop)).toEqual(expected);
  });

  it("is empty without rows", () => {
    expect(headingStack([], 0)).toEqual([]);
  });

  it("stacks three levels and drops a level when a shallower heading takes over", () => {
    const deep: TableRow[] = [
      heading("A", 0),
      heading("A1", 1),
      heading("A1a", 2),
      variable("v", "A1a", 3),
      variable("w", "A1a", 3),
      heading("A2", 1),
      variable("x", "A2", 2),
    ];
    expect(headingStack(deep, 0)).toEqual(["A", "A1", "A1a"]);
    expect(headingStack(deep, 144)).toEqual(["A", "A1", "A1a"]);
    expect(headingStack(deep, 192)).toEqual(["A", "A2"]);
  });
});
