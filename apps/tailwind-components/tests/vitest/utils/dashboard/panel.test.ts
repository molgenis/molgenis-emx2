import { afterEach, describe, expect, it, vi } from "vitest";
import type { IDashboardPanel } from "../../../../types/dashboard";
import {
  asChart,
  asTable,
  canBeChart,
  parsePanels,
  withoutColumn,
  withoutLevel,
} from "../../../../app/utils/dashboard/panel";
import * as c from "./fixtures";

const chart = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  selected: ["Active", null],
  layout: { height: 2, width: 2 },
};
const pivot = {
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }, { path: ["subpopulations", "countries"] }],
  columns: { path: ["countries"] },
  selected: { rows: [], columns: [null] },
  layout: { height: 4, width: 3 },
};

const count = {
  id: "p3",
  kind: "count",
  path: ["subpopulations"],
  layout: { height: 2, width: 1 },
};

describe("parsePanels", () => {
  afterEach(() => vi.restoreAllMocks());

  it("keeps a valid chart and a valid pivot as they are", () => {
    expect(parsePanels([chart, pivot])).toEqual([chart, pivot]);
  });

  it("accepts a chart from an old URL that carries drill, and ignores the field", () => {
    const parsed = parsePanels([{ ...chart, drill: ["Adult population"] }]);
    expect(parsed).toEqual([chart]);
    expect(parsed[0]).not.toHaveProperty("drill");
  });
  it("keeps hideEmpty on a pivot, treats a missing one as off, and drops a pivot whose hideEmpty is not a boolean", () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => {});
    expect(parsePanels([{ ...pivot, hideEmpty: true }])).toEqual([
      { ...pivot, hideEmpty: true },
    ]);
    expect(parsePanels([pivot])[0]).not.toHaveProperty("hideEmpty");
    expect(parsePanels([{ ...pivot, hideEmpty: "yes" }])).toEqual([]);
    expect(errors).toHaveBeenCalledTimes(1);
  });

  it("ignores an order from an old URL or saved dashboard, and does not keep it", () => {
    const parsed = parsePanels([
      { ...chart, order: "label" },
      { ...pivot, order: "ontology" },
    ]);
    expect(parsed).toEqual([chart, pivot]);
    parsed.forEach((panel) => expect(panel).not.toHaveProperty("order"));
  });

  it("keeps a count tile on the root, with an empty path, and one on a reached table", () => {
    const root = { ...count, id: "p4", path: [] };
    expect(parsePanels([count, root])).toEqual([count, root]);
  });

  it("accepts a pivot without a column dimension", () => {
    const { columns: _, ...rows } = pivot;
    expect(parsePanels([rows])).toEqual([rows]);
  });

  it.each([
    ["a number", 1],
    ["an empty object", {}],
    ["a chart without selected", { ...chart, selected: undefined }],
    ["a chart with an unknown view", { ...chart, view: "pie" }],
    [
      "a chart with an empty path",
      { ...chart, dimension: { ...chart.dimension, path: [] } },
    ],
    ["a pivot without selected rows", { ...pivot, selected: {} }],
    ["a count tile without a path", { ...count, path: undefined }],
    ["a count tile with a path that holds a number", { ...count, path: [1] }],
    ["a pivot with a broken row level", { ...pivot, rows: [{ path: [] }] }],
  ])("drops %s, keeps the valid panel beside it and reports", (_, bad) => {
    const error = vi.spyOn(console, "error").mockImplementation(() => {});
    expect(parsePanels([bad, chart])).toEqual([chart]);
    expect(error).toHaveBeenCalledTimes(1);
  });
});

type Chart = Extract<IDashboardPanel, { kind: "chart" }>;
type Pivot = Extract<IDashboardPanel, { kind: "pivot" }>;

const theChart = chart as Chart;
const thePivot = pivot as Pivot;

describe("a chart in table view", () => {
  it("parses from a stored chart with view table as a pivot with its one dimension as row level 1, keeping selection and layout", () => {
    const [parsed] = parsePanels([{ ...chart, view: "table" }]);
    expect(parsed).toEqual({
      id: "p1",
      kind: "pivot",
      rows: [{ path: ["status"] }],
      selected: { rows: ["Active", null], columns: [] },
      layout: { height: 2, width: 2 },
    });
  });

  it("parses a pivot without rows as an empty table, so a saved empty table loads", () => {
    const empty = { ...pivot, rows: [], columns: undefined };
    expect(parsePanels([empty])).toEqual([empty]);
  });
});

describe("asTable and asChart", () => {
  it("turns a chart into a one-level table and keeps its selections on the rows", () => {
    expect(asTable(theChart)).toEqual({
      id: "p1",
      kind: "pivot",
      rows: [{ path: ["status"] }],
      selected: { rows: ["Active", null], columns: [] },
      layout: { height: 2, width: 2 },
    });
  });

  it("turns a table with one row level and no column back into a chart and keeps its row selections", () => {
    const table = {
      ...asTable(theChart),
      hideEmpty: true,
      selected: { rows: ["Lost"], columns: [] },
    };
    expect(canBeChart(table)).toBe(true);
    expect(asChart(table)).toEqual({
      id: "p1",
      kind: "chart",
      dimension: { path: ["status"] },
      view: "chart",
      selected: ["Lost"],
      layout: { height: 2, width: 2 },
    });
  });

  it.each([
    [
      "two row levels",
      { ...asTable(theChart), rows: [{ path: ["a"] }, { path: ["b"] }] },
    ],
    ["a column", { ...asTable(theChart), columns: { path: ["countries"] } }],
    ["no row level", { ...asTable(theChart), rows: [] }],
  ])("cannot go back to a chart with %s", (_, table) => {
    expect(canBeChart(table as Pivot)).toBe(false);
    expect(asChart(table as Pivot)).toBeNull();
  });
});

describe("withoutLevel and withoutColumn", () => {
  const table: Pivot = {
    ...thePivot,
    selected: { rows: ["Lost"], columns: ["Belgium"] },
    hideEmpty: true,
  };

  it("removes a later row level and keeps every selection", () => {
    expect(withoutLevel(table, 1)).toEqual({
      ...table,
      rows: [{ path: ["design"] }],
    });
  });

  it("removes row level 1 and clears the row selection, which belonged to it", () => {
    const next = withoutLevel(table, 0);
    expect(next.rows).toEqual([{ path: ["subpopulations", "countries"] }]);
    expect(next.selected).toEqual({ rows: [], columns: ["Belgium"] });
    expect(next.columns).toEqual({ path: ["countries"] });
  });

  it("makes the column the only row level when the last row level goes, with the column selection as its row selection", () => {
    const one = { ...table, rows: [{ path: ["design"] }] } as Pivot;
    const next = withoutLevel(one, 0);
    expect(next.rows).toEqual([{ path: ["countries"] }]);
    expect(next).not.toHaveProperty("columns");
    expect(next.selected).toEqual({ rows: ["Belgium"], columns: [] });
    expect(next.hideEmpty).toBe(true);
  });

  it("leaves an empty table when nothing is left", () => {
    const alone = asTable(theChart);
    const next = withoutLevel(alone, 0);
    expect(next.rows).toEqual([]);
    expect(next.selected).toEqual({ rows: [], columns: [] });
  });

  it("removes the column and its selection only", () => {
    const next = withoutColumn(table);
    expect(next).not.toHaveProperty("columns");
    expect(next.rows).toEqual(table.rows);
    expect(next.selected).toEqual({ rows: ["Lost"], columns: [] });
  });
});

describe("hideSubtotals", () => {
  afterEach(() => vi.restoreAllMocks());

  it("parses as an optional boolean, and an old pivot without it keeps parsing", () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => {});
    expect(parsePanels([{ ...pivot, hideSubtotals: true }])).toEqual([
      { ...pivot, hideSubtotals: true },
    ]);
    expect(parsePanels([pivot])[0]).not.toHaveProperty("hideSubtotals");
    expect(parsePanels([{ ...pivot, hideSubtotals: "no" }])).toEqual([]);
    expect(errors).toHaveBeenCalledTimes(1);
  });

  it("stays on the table when a row level is removed", () => {
    const table = { ...thePivot, hideSubtotals: true } as Pivot;
    expect(withoutLevel(table, 1).hideSubtotals).toBe(true);
    expect(
      withoutLevel({ ...table, rows: [table.rows[0]!] }, 0).hideSubtotals
    ).toBe(true);
  });
});

describe("the count view", () => {
  afterEach(() => vi.restoreAllMocks());

  it("parses on a chart and a table, and an old panel without it keeps parsing", () => {
    expect(parsePanels([{ ...chart, view: "count" }])).toEqual([
      { ...chart, view: "count" },
    ]);
    expect(parsePanels([{ ...pivot, view: "count" }])).toEqual([
      { ...pivot, view: "count" },
    ]);
    expect(parsePanels([pivot])[0]).not.toHaveProperty("view");
    const errors = vi.spyOn(console, "error").mockImplementation(() => {});
    expect(
      parsePanels([
        { ...pivot, view: "chart" },
        { ...chart, view: "other" },
      ])
    ).toEqual([]);
    expect(errors).toHaveBeenCalledTimes(2);
  });

  it("stays on the table when a level goes, and the chart made from it is a chart again", () => {
    const table = {
      ...pivot,
      rows: [pivot.rows[0]!, pivot.rows[1]!],
      view: "count",
    } as Parameters<typeof withoutLevel>[0];
    expect(withoutLevel(table, 1)).toHaveProperty("view", "count");
    const single = {
      ...table,
      rows: [table.rows[0]!],
      columns: undefined,
    } as Parameters<typeof asChart>[0];
    expect(asChart(single)).toHaveProperty("view", "chart");
  });
});

describe("hideNone", () => {
  afterEach(() => vi.restoreAllMocks());

  it("parses as an optional boolean on a chart and a table, and an old panel keeps parsing", () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => {});
    expect(
      parsePanels([
        { ...chart, hideNone: true },
        { ...pivot, hideNone: true },
      ])
    ).toEqual([
      { ...chart, hideNone: true },
      { ...pivot, hideNone: true },
    ]);
    expect(
      parsePanels([chart, pivot]).some((panel) => "hideNone" in panel)
    ).toBe(false);
    expect(parsePanels([{ ...chart, hideNone: "yes" }])).toEqual([]);
    expect(errors).toHaveBeenCalledTimes(1);
  });

  it("stays when a chart becomes a table and back, and when a level goes", () => {
    const hidden = { ...chart, hideNone: true } as Parameters<
      typeof asTable
    >[0];
    const table = asTable(hidden);
    expect(table).toHaveProperty("hideNone", true);
    expect(asChart(table)).toHaveProperty("hideNone", true);
    expect(
      asTable({ ...chart } as Parameters<typeof asTable>[0])
    ).not.toHaveProperty("hideNone");
    const two = { ...pivot, hideNone: true } as Parameters<
      typeof withoutLevel
    >[0];
    expect(withoutLevel(two, 1)).toHaveProperty("hideNone", true);
  });
});
