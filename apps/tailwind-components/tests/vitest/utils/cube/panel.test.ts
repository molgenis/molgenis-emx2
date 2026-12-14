import { afterEach, describe, expect, it, vi } from "vitest";
import { parsePanels } from "../../../../app/utils/cube/panel";

const chart = {
  id: "p1",
  kind: "chart",
  dimension: { rootTableId: "Collections", path: ["status"] },
  view: "chart",
  drill: [],
  selected: ["Active", null],
};
const pivot = {
  id: "p2",
  kind: "pivot",
  rows: { rootTableId: "Collections", path: ["design"] },
  columns: { rootTableId: "Collections", path: ["countries"] },
  expanded: [
    {
      at: ["Longitudinal"],
      by: { rootTableId: "Collections", path: ["subpopulations", "countries"] },
    },
  ],
  selected: { rows: [], columns: [null] },
};

describe("parsePanels", () => {
  afterEach(() => vi.restoreAllMocks());

  it("keeps a valid chart and a valid pivot as they are", () => {
    expect(parsePanels([chart, pivot])).toEqual([chart, pivot]);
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
    [
      "a pivot with a broken expanded entry",
      { ...pivot, expanded: [{ at: [] }] },
    ],
  ])("drops %s, keeps the valid panel beside it and reports", (_, bad) => {
    const error = vi.spyOn(console, "error").mockImplementation(() => {});
    expect(parsePanels([bad, chart])).toEqual([chart]);
    expect(error).toHaveBeenCalledTimes(1);
  });
});
