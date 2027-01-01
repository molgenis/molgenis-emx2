import { afterEach, describe, expect, it, vi } from "vitest";
import type { IDashboardPanel } from "../../../../types/dashboard";
import {
  defaultOrder,
  orderChoices,
  parsePanels,
  validOrder,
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
    ["a pivot with no row level", { ...pivot, rows: [] }],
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
