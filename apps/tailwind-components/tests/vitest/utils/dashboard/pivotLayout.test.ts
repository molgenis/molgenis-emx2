import { describe, expect, it } from "vitest";
import {
  layoutRows,
  type IPivotRow,
} from "../../../../app/utils/dashboard/pivot";

const row = (
  label: string,
  depth: number,
  over: Partial<IPivotRow> = {}
): IPivotRow => ({
  key: label,
  label,
  depth,
  selectable: false,
  selected: false,
  zoom: false,
  open: null,
  cells: ["1 collection"],
  total: null,
  ...over,
});

const control = (label: string, depth: number): IPivotRow =>
  row(label, depth, { control: "more", cells: [] });

const shape = (
  rows: IPivotRow[],
  levels: number,
  hideEmpty = false,
  hideSubtotals = false
) =>
  layoutRows(rows, levels, hideEmpty, hideSubtotals).map((line) =>
    line.lead.map(
      (cell) => `${cell.row.label}:${cell.kind}:${cell.rowSpan}x${cell.colSpan}`
    )
  );

describe("layoutRows", () => {
  const rows = [
    row("A", 0, { open: true }),
    row("a1", 1),
    row("a2", 1),
    control("more", 1),
    row("B", 0, { open: false }),
    row("C", 0),
  ];

  it("spans an open parent over its sub-rows, a control row and its own Total row", () => {
    expect(shape(rows, 2)).toEqual([
      ["A:label:4x1", "a1:label:1x1"],
      ["a2:label:1x1"],
      ["more:control:1x1"],
      ["A:total:1x1"],
      ["B:label:1x1", "B:total:1x1"],
      ["C:label:1x2"],
    ]);
  });

  it("lets leaves, controls and Totals span the level columns to their right", () => {
    const three = [
      row("A", 0, { open: true }),
      row("a1", 1),
      control("more", 1),
      row("B", 0, { open: true }),
      row("b1", 1, { open: true }),
      row("b1x", 2),
    ];
    expect(shape(three, 3)).toEqual([
      ["A:label:3x1", "a1:label:1x2"],
      ["more:control:1x2"],
      ["A:total:1x2"],
      ["B:label:3x1", "b1:label:2x1", "b1x:label:1x1"],
      ["b1:total:1x1"],
      ["B:total:1x2"],
    ]);
  });

  it("keeps the data of a Total row as the parent's own", () => {
    const lines = layoutRows(rows, 2, false);
    expect(lines[3]!.data).toBe(rows[0]);
    expect(lines[0]!.data).toBe(rows[1]);
  });

  it("drops empty rows when asked, and shrinks the span of the parent", () => {
    const empty = [
      row("A", 0, { open: true }),
      row("a1", 1, { cells: [null] }),
      row("a2", 1),
      row("B", 0, { cells: [null] }),
    ];
    expect(shape(empty, 2, true)).toEqual([
      ["A:label:2x1", "a2:label:1x1"],
      ["A:total:1x1"],
    ]);
  });

  it("keeps a parent whose own cells are empty while a sub-row is not", () => {
    const only = [row("A", 0, { open: true, cells: [null] }), row("a1", 1)];
    expect(shape(only, 2, true)).toEqual([
      ["A:label:2x1", "a1:label:1x1"],
      ["A:total:1x1"],
    ]);
  });
});

describe("layoutRows without subtotals", () => {
  const rows = [
    row("A", 0, { open: true }),
    row("a1", 1),
    row("a2", 1),
    control("more", 1),
    row("B", 0, { open: false }),
    row("C", 0),
  ];

  it("drops the Total row of an open block and shrinks the span, and keeps a closed row and a leaf as they were", () => {
    expect(shape(rows, 2, false, true)).toEqual([
      ["A:label:3x1", "a1:label:1x1"],
      ["a2:label:1x1"],
      ["more:control:1x1"],
      ["B:label:1x1", "B:total:1x1"],
      ["C:label:1x2"],
    ]);
  });

  it("keeps the spans of every outer level on three levels", () => {
    const three = [
      row("A", 0, { open: true }),
      row("a1", 1, { open: true }),
      row("a1x", 2),
      row("a1y", 2),
      row("a2", 1),
    ];
    expect(shape(three, 3, false, true)).toEqual([
      ["A:label:3x1", "a1:label:2x1", "a1x:label:1x1"],
      ["a1y:label:1x1"],
      ["a2:label:1x2"],
    ]);
  });

  it("still drops empty rows, and a block whose sub-rows are all empty goes with them", () => {
    const empty = [
      row("A", 0, { open: true, cells: [null] }),
      row("a1", 1, { cells: [null] }),
      row("B", 0, { open: true }),
      row("b1", 1),
      row("b2", 1, { cells: [null] }),
    ];
    expect(shape(empty, 2, true, true)).toEqual([
      ["B:label:1x1", "b1:label:1x1"],
    ]);
  });
});
