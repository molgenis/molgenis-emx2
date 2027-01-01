import { afterEach, describe, expect, it, vi } from "vitest";
import type { IDashboardPanel } from "../../../../types/dashboard";
import {
  asChart,
  asTable,
  canBeChart,
  defaultOrder,
  orderChoices,
  parsePanels,
  validOrder,
  withoutColumn,
  withoutLevel,
} from "../../../../app/utils/dashboard/panel";
import * as c from "./fixtures";

const chart = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  order: "count",
  selected: ["Active", null],
  layout: { height: 2, width: 2 },
};
const pivot = {
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }, { path: ["subpopulations", "countries"] }],
  columns: { path: ["countries"] },
  order: "label",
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

  it.each([
    ["no order", undefined],
    ["an order that does not exist", "random"],
  ])("gives a panel with %s the count order, and keeps it", (_, order) => {
    const { order: _drop, ...rest } = chart;
    expect(
      parsePanels([
        { ...rest, order },
        { ...pivot, order },
      ])
    ).toEqual([chart, { ...pivot, order: "count" }]);
  });

  it("keeps the ontology order of a chart and a pivot", () => {
    expect(
      parsePanels([
        { ...chart, order: "ontology" },
        { ...pivot, order: "ontology" },
      ]).map((panel) => panel.kind !== "count" && panel.order)
    ).toEqual(["ontology", "ontology"]);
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

describe("orderChoices", () => {
  const withOrder = (id: string) => c.withOrder(c.columnsOf[id]!);
  const resolve = (d: { path: string[] }) =>
    d.path.map((id) => (id === "design" ? withOrder(id) : c.columnsOf[id]!));
  const onChart = (path: string[]): IDashboardPanel => ({
    id: "p1",
    kind: "chart",
    layout: { height: 4, width: 1 },
    dimension: { path },
    view: "chart",
    order: "count",
    selected: [],
  });
  const onPivot = (rows: string[][], columns?: string[]): IDashboardPanel => ({
    id: "p2",
    kind: "pivot",
    layout: { height: 4, width: 2 },
    rows: [{ path: rows[0]! }, ...rows.slice(1).map((path) => ({ path }))],
    ...(columns ? { columns: { path: columns } } : {}),
    order: "count",
    selected: { rows: [], columns: [] },
  });
  const count: IDashboardPanel = {
    id: "p3",
    kind: "count",
    layout: { height: 2, width: 1 },
    path: [],
  };

  it.each([
    ["a status", ["status"], ["count", "label"]],
    [
      "an ontology that carries order",
      ["design"],
      ["count", "ontology", "label"],
    ],
    ["a year, which stays in value order", ["startDate"], []],
  ])("for a chart on %s", (_, path, offered) => {
    expect(orderChoices(onChart(path), resolve)).toEqual(offered);
  });

  it("for a pivot offers what its axes offer: ontology when one axis carries order, none when every axis is a year", () => {
    expect(orderChoices(onPivot([["status"]], ["design"]), resolve)).toEqual([
      "count",
      "ontology",
      "label",
    ]);
    expect(orderChoices(onPivot([["status"]]), resolve)).toEqual([
      "count",
      "label",
    ]);
    expect(
      orderChoices(onPivot([["startDate"]], ["startDate"]), resolve)
    ).toEqual([]);
  });

  it("offers a count tile nothing", () => {
    expect(orderChoices(count, resolve)).toEqual([]);
  });
});

describe("defaultOrder", () => {
  it("is ontology for an ontology that carries order, and count for every other dimension", () => {
    expect(defaultOrder([c.withOrder(c.columnsOf.design!)])).toBe("ontology");
    expect(defaultOrder([c.columnsOf.status!])).toBe("count");
    expect(defaultOrder([c.columnsOf.startDate!])).toBe("count");
  });
});

describe("validOrder", () => {
  const resolve = (d: { path: string[] }) =>
    d.path.map((id) =>
      id === "design" ? c.withOrder(c.columnsOf[id]!) : c.columnsOf[id]!
    );
  const onPivot = (rows: string[], order: "count" | "ontology" | "label") =>
    ({
      id: "p2",
      kind: "pivot",
      layout: { height: 4, width: 2 },
      rows: [{ path: rows }],
      order,
      selected: { rows: [], columns: [] },
    } as IDashboardPanel);

  it("keeps an order the axes still offer", () => {
    const panel = onPivot(["design"], "ontology");
    expect(validOrder(panel, resolve)).toBe(panel);
  });

  it("falls back to the default of the first axis when the order is no longer offered", () => {
    expect(validOrder(onPivot(["status"], "ontology"), resolve)).toMatchObject({
      order: "count",
    });
  });
});

type Chart = Extract<IDashboardPanel, { kind: "chart" }>;
type Pivot = Extract<IDashboardPanel, { kind: "pivot" }>;

const theChart = chart as Chart;
const thePivot = pivot as Pivot;

describe("a chart in table view", () => {
  it("parses from a stored chart with view table as a pivot with its one dimension as row level 1, keeping order, selection and layout", () => {
    const [parsed] = parsePanels([{ ...chart, view: "table" }]);
    expect(parsed).toEqual({
      id: "p1",
      kind: "pivot",
      rows: [{ path: ["status"] }],
      order: "count",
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
      order: "count",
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
      order: "count",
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
