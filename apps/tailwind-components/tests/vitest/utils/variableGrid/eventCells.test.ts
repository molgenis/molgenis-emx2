import { describe, it, expect } from "vitest";
import {
  cellKey,
  variableKey,
} from "../../../../app/utils/variableGrid/cellKey";
import { cellsInScope } from "../../../../app/utils/variableGrid/selection";
import { eventCellKeys } from "../../../../app/utils/variableGrid/eventCells";
import type {
  Count,
  IGridVariable,
  IGridView,
} from "../../../../types/variableGrid";

const v = (name: string): IGridVariable => ({ table: { name: "T" }, name });
const idOf = (x: IGridVariable) =>
  variableKey({ table: x.table.name, name: x.name });
const count: Count = { kind: "count", n: 3 };
const below: Count = { kind: "belowThreshold" };
const none: Count = { kind: "noData" };

const all = [v("a"), v("b"), v("c")];
const cells = new Map([
  [
    idOf(all[0]!),
    new Map<string, Count>([
      ["E1", count],
      ["E2", none],
    ]),
  ],
  [
    idOf(all[1]!),
    new Map<string, Count>([
      ["E1", below],
      ["E2", count],
    ]),
  ],
  [idOf(all[2]!), new Map<string, Count>([["E1", none]])],
]);

describe("eventCellKeys", () => {
  it.each([
    ["every variable, an event with data", all, "E1"],
    ["a subset of variables", [all[1]!], "E2"],
    ["no variables", [], "E1"],
    ["an event nobody has", all, "E9"],
  ])("equals the column scope of the same variables: %s", (_c, rows, event) => {
    const view: IGridView = {
      variables: all,
      topics: [],
      collectionEvents: ["E1", "E2"],
      visibleVariables: new Set(rows.map(idOf)),
      visibleCollectionEvents: new Set(["E1", "E2", "E9"]),
      counts: { total: count, cells },
    };
    const expected = cellsInScope(
      { kind: "column", collectionEvent: event },
      view
    ).map(cellKey);
    expect(eventCellKeys(rows, event, cells, idOf)).toEqual(expected);
  });
});
