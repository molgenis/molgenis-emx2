import { afterEach, describe, expect, it, vi } from "vitest";
import { parsePanels } from "../../../../app/utils/cube/panel";

const chart = {
  id: "p1",
  kind: "chart",
  dimension: { rootTableId: "Collections", path: ["status"] },
  view: "chart",
  drill: [],
  order: "count",
  selected: ["Active", null],
};
const pivot = {
  id: "p2",
  kind: "pivot",
  rows: [
    { rootTableId: "Collections", path: ["design"] },
    { rootTableId: "Collections", path: ["subpopulations", "countries"] },
  ],
  columns: { rootTableId: "Collections", path: ["countries"] },
  order: "label",
  selected: { rows: [], columns: [null] },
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

  it("opens a pivot from an older URL: one row dimension becomes one level, and expanded is dropped", () => {
    const { rows: _, ...rest } = pivot;
    const older = {
      ...rest,
      rows: { rootTableId: "Collections", path: ["design"] },
      expanded: [
        {
          at: ["Longitudinal"],
          by: { rootTableId: "Collections", path: ["subpopulations"] },
        },
      ],
    };
    expect(parsePanels([older])).toEqual([
      { ...rest, rows: [{ rootTableId: "Collections", path: ["design"] }] },
    ]);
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
    ["a pivot with a broken row level", { ...pivot, rows: [{ path: [] }] }],
  ])("drops %s, keeps the valid panel beside it and reports", (_, bad) => {
    const error = vi.spyOn(console, "error").mockImplementation(() => {});
    expect(parsePanels([bad, chart])).toEqual([chart]);
    expect(error).toHaveBeenCalledTimes(1);
  });
});
