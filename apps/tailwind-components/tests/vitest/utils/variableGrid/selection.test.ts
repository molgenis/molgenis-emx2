import { describe, it, expect } from "vitest";
import { cellKey } from "../../../../app/utils/variableGrid/cellKey";
import {
  cellsInScope,
  checkState,
  toggleScope,
} from "../../../../app/utils/variableGrid/selection";
import type {
  CheckState,
  Count,
  IGridVariable,
  IGridView,
  ITopic,
  SelectionScope,
} from "../../../../types/variableGrid";

const n: Count = { kind: "count", n: 3 };
const below: Count = { kind: "belowThreshold" };
const none: Count = { kind: "noData" };

const topics: ITopic[] = [
  { name: "Lifestyle" },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Anthropometry" },
];

const variables: IGridVariable[] = [
  { name: "fruit", keywords: [{ name: "Diet" }], variableSet: { name: "S1" } },
  { name: "bmi", keywords: [{ name: "Anthropometry" }, { name: "Lifestyle" }] },
  { name: "hidden", keywords: [{ name: "Diet" }], variableSet: { name: "S1" } },
  { name: "empty", keywords: [{ name: "Diet" }] },
];

const cells = new Map<string, Map<string, Count>>([
  [
    "fruit",
    new Map<string, Count>([
      ["e1", n],
      ["e2", below],
      ["e3", n],
    ]),
  ],
  [
    "bmi",
    new Map<string, Count>([
      ["e1", n],
      ["e2", n],
      ["e3", none],
    ]),
  ],
  [
    "hidden",
    new Map<string, Count>([
      ["e1", n],
      ["e2", n],
      ["e3", n],
    ]),
  ],
  ["empty", new Map([["e1", none]])],
]);

const view: IGridView = {
  variables,
  topics,
  collectionEvents: ["e1", "e2", "e3"],
  visibleVariables: new Set(["fruit", "bmi", "empty"]),
  visibleCollectionEvents: new Set(["e1", "e2"]),
  counts: { total: { kind: "count", n: 10 }, cells },
};

const key = (variable: string, collectionEvent: string) =>
  cellKey({ variable, collectionEvent });
const inScope = (scope: SelectionScope) =>
  cellsInScope(scope, view).map(cellKey).sort();

describe("cellsInScope", () => {
  it.each<[string, SelectionScope, string[]]>([
    [
      "a cell with a count",
      { kind: "cell", cell: { variable: "fruit", collectionEvent: "e1" } },
      [key("fruit", "e1")],
    ],
    [
      "a cell below threshold has data",
      { kind: "cell", cell: { variable: "fruit", collectionEvent: "e2" } },
      [key("fruit", "e2")],
    ],
    [
      "a cell without data",
      { kind: "cell", cell: { variable: "empty", collectionEvent: "e1" } },
      [],
    ],
    [
      "a cell in a hidden row",
      { kind: "cell", cell: { variable: "hidden", collectionEvent: "e1" } },
      [],
    ],
    [
      "a row, over visible columns with data",
      { kind: "row", variable: "bmi" },
      [key("bmi", "e1"), key("bmi", "e2")],
    ],
    [
      "a row skips hidden columns",
      { kind: "row", variable: "fruit" },
      [key("fruit", "e1"), key("fruit", "e2")],
    ],
    [
      "a column skips hidden rows and cells without data",
      { kind: "column", collectionEvent: "e1" },
      [key("bmi", "e1"), key("fruit", "e1")],
    ],
    ["a hidden column", { kind: "column", collectionEvent: "e3" }, []],
    [
      "a topic covers its child topics and skips hidden rows",
      { kind: "topic", topic: "Lifestyle" },
      [
        key("bmi", "e1"),
        key("bmi", "e2"),
        key("fruit", "e1"),
        key("fruit", "e2"),
      ],
    ],
    [
      "the second topic of a variable under two topics",
      { kind: "topic", topic: "Anthropometry" },
      [key("bmi", "e1"), key("bmi", "e2")],
    ],
    [
      "a variable set, skipping hidden rows",
      { kind: "set", set: "S1" },
      [key("fruit", "e1"), key("fruit", "e2")],
    ],
    [
      "all",
      { kind: "all" },
      [
        key("bmi", "e1"),
        key("bmi", "e2"),
        key("fruit", "e1"),
        key("fruit", "e2"),
      ],
    ],
    [
      "everything, ignoring hiding but needing data",
      { kind: "everything" },
      [
        key("bmi", "e1"),
        key("bmi", "e2"),
        key("fruit", "e1"),
        key("fruit", "e2"),
        key("fruit", "e3"),
        key("hidden", "e1"),
        key("hidden", "e2"),
        key("hidden", "e3"),
      ].sort(),
    ],
  ])("%s", (_case, scope, expected) => {
    expect(inScope(scope)).toEqual(expected);
  });
});

describe("toggleScope and checkState", () => {
  const row: SelectionScope = { kind: "row", variable: "bmi" };

  it("selects every cell of a scope that is not fully selected", () => {
    const next = toggleScope(new Set(), row, view);
    expect([...next].sort()).toEqual([key("bmi", "e1"), key("bmi", "e2")]);
  });

  it("completes a partly selected scope", () => {
    const next = toggleScope(new Set([key("bmi", "e1")]), row, view);
    expect(checkState(next, row, view)).toBe("checked");
  });

  it("clears a fully selected scope and keeps other cells", () => {
    const other = key("fruit", "e1");
    const next = toggleScope(
      new Set([key("bmi", "e1"), key("bmi", "e2"), other]),
      row,
      view
    );
    expect([...next]).toEqual([other]);
  });

  it("does not change its input", () => {
    const input = new Set<string>();
    toggleScope(input, row, view);
    expect(input.size).toBe(0);
  });

  it("a variable under two topics shares one selection", () => {
    const next = toggleScope(
      new Set(),
      { kind: "topic", topic: "Anthropometry" },
      view
    );
    expect(checkState(next, row, view)).toBe("checked");
    expect(checkState(next, { kind: "topic", topic: "Lifestyle" }, view)).toBe(
      "indeterminate"
    );
  });

  it("everything selects hidden rows too", () => {
    const next = toggleScope(new Set(), { kind: "everything" }, view);
    expect(next.has(key("hidden", "e3"))).toBe(true);
  });

  it.each<[string, string[], CheckState]>([
    ["unchecked when nothing is selected", [], "unchecked"],
    ["indeterminate when partly selected", [key("bmi", "e1")], "indeterminate"],
    [
      "checked when all are selected",
      [key("bmi", "e1"), key("bmi", "e2")],
      "checked",
    ],
  ])("is %s", (_case, selected, expected) => {
    expect(checkState(new Set(selected), row, view)).toBe(expected);
  });

  it("is unchecked for a scope without cells", () => {
    expect(
      checkState(
        new Set([key("bmi", "e1")]),
        { kind: "column", collectionEvent: "e3" },
        view
      )
    ).toBe("unchecked");
  });

  describe("a selection that is later hidden", () => {
    const selected = new Set([key("hidden", "e1"), key("bmi", "e1")]);

    it("stays in the selection when another scope is toggled", () => {
      const next = toggleScope(selected, row, view);
      expect(next.has(key("hidden", "e1"))).toBe(true);
    });

    it("does not count towards the state of visible scopes", () => {
      expect(
        checkState(new Set([key("hidden", "e1")]), { kind: "all" }, view)
      ).toBe("unchecked");
    });
  });
});
