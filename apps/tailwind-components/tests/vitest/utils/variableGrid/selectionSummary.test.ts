import { describe, it, expect } from "vitest";
import { cellKey } from "../../../../app/utils/variableGrid/cellKey";
import {
  selectionSummary,
  summaryLine,
} from "../../../../app/utils/variableGrid/selectionSummary";
import type { IGridVariable } from "../../../../types/variableGrid";

const variables: IGridVariable[] = [
  { table: { name: "T" }, name: "a", label: "Alpha" },
  { table: { name: "T" }, name: "b" },
  { table: { name: "U" }, name: "a", label: "Other alpha" },
];
const cell = (table: string, name: string, collectionEvent: string) =>
  cellKey({ variable: { table, name }, collectionEvent });

describe("selectionSummary", () => {
  it.each([
    ["nothing", [], 0, 0, 0],
    ["one cell", [cell("T", "a", "e1")], 1, 1, 1],
    [
      "two events on one variable",
      [cell("T", "a", "e1"), cell("T", "a", "e2")],
      1,
      2,
      2,
    ],
    [
      "same name in two tables counts twice",
      [cell("T", "a", "e1"), cell("U", "a", "e1")],
      2,
      1,
      2,
    ],
    [
      "a grid of 2 variables by 2 events",
      [
        cell("T", "a", "e1"),
        cell("T", "a", "e2"),
        cell("T", "b", "e1"),
        cell("T", "b", "e2"),
      ],
      2,
      2,
      4,
    ],
  ])(
    "counts distinct variables, events and cells: %s",
    (_c, keys, v, e, cells) => {
      const s = selectionSummary(new Set(keys), variables, ["e1", "e2", "e3"]);
      expect([s.variables.length, s.events.length, s.cells]).toEqual([
        v,
        e,
        cells,
      ]);
    }
  );

  it("lists variable labels (name when no label) in grid order and events in column order", () => {
    const s = selectionSummary(
      new Set([
        cell("T", "b", "e2"),
        cell("U", "a", "e1"),
        cell("T", "a", "e3"),
      ]),
      variables,
      ["e3", "e1", "e2"]
    );
    expect(s.variables.map((v) => v.label)).toEqual([
      "Alpha",
      "b",
      "Other alpha",
    ]);
    expect(s.events).toEqual(["e3", "e1", "e2"]);
  });
});

describe("summaryLine", () => {
  it.each([
    [[], "0 variables · 0 collection events · 0 cells"],
    [[cell("T", "a", "e1")], "1 variable · 1 collection event · 1 cell"],
    [
      [cell("T", "a", "e1"), cell("T", "b", "e2"), cell("T", "b", "e1")],
      "2 variables · 2 collection events · 3 cells",
    ],
  ])("reads %j", (keys, expected) => {
    expect(
      summaryLine(selectionSummary(new Set(keys), variables, ["e1", "e2"]))
    ).toBe(expected);
  });
});
