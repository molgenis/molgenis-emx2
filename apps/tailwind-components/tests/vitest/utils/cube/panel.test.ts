import { afterEach, describe, expect, it, vi } from "vitest";
import type { ICubePanel } from "../../../../types/cube";
import { offersOrder, parsePanels } from "../../../../app/utils/cube/panel";
import * as c from "./fixtures";

const chart = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  drill: [],
  order: "count",
  selected: ["Active", null],
  layout: { height: "half", width: 2 },
};
const pivot = {
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }, { path: ["subpopulations", "countries"] }],
  columns: { path: ["countries"] },
  order: "label",
  selected: { rows: [], columns: [null] },
  layout: { height: "full", width: 3 },
};

const count = {
  id: "p3",
  kind: "count",
  path: ["subpopulations"],
  layout: { height: "half", width: 1 },
};

describe("parsePanels", () => {
  afterEach(() => vi.restoreAllMocks());

  it("keeps a valid chart and a valid pivot as they are", () => {
    expect(parsePanels([chart, pivot])).toEqual([chart, pivot]);
  });

  it.each([
    ["no order", undefined],
    ["an order nobody offers yet", "ontology"],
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

describe("offersOrder", () => {
  const panels = (path: string[]) => ({
    chart: { ...chart, dimension: { path } } as ICubePanel,
    pivot: { ...pivot, rows: [{ path }], columns: undefined } as ICubePanel,
  });

  it.each([
    ["a status", ["status"], true],
    ["a list of countries", ["countries"], true],
    ["a year, which stays in value order", ["startDate"], false],
  ])("for a chart or a one-axis pivot on %s: %s", (_, path, offered) => {
    const { chart: onChart, pivot: onPivot } = panels(path);
    expect(offersOrder(onChart, c.resolve)).toBe(offered);
    expect(offersOrder(onPivot, c.resolve)).toBe(offered);
  });

  it("is offered to a pivot while one of its axes is not a year, and never to a count tile", () => {
    const mixed = {
      ...pivot,
      rows: [{ path: ["startDate"] }],
      columns: { path: ["status"] },
    } as ICubePanel;
    expect(offersOrder(mixed, c.resolve)).toBe(true);
    expect(
      offersOrder(
        {
          id: "t",
          kind: "count",
          path: [],
          layout: chart.layout,
        } as ICubePanel,
        c.resolve
      )
    ).toBe(false);
  });
});
