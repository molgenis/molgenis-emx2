import { describe, expect, it } from "vitest";
import {
  defaultLayout,
  movePanel,
  parseLayout,
} from "../../../../app/utils/cube/layout";
import { parsePanels } from "../../../../app/utils/cube/panel";

const chart = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  drill: [],
  order: "count",
  selected: [],
  layout: { height: "half", width: 3 },
};
const pivot = {
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }],
  order: "count",
  selected: { rows: [], columns: [] },
  layout: { height: "full", width: 1 },
};

const count = {
  id: "p3",
  kind: "count",
  path: ["subpopulations"],
  layout: { height: "full", width: 3 },
};

describe("the default layout of a panel kind", () => {
  it("is a chart full height and 1 column, a pivot table full height and 2 columns, a count tile quarter height and 1 column", () => {
    expect(defaultLayout("chart")).toEqual({ height: "full", width: 1 });
    expect(defaultLayout("pivot")).toEqual({ height: "full", width: 2 });
    expect(defaultLayout("count")).toEqual({ height: "quarter", width: 1 });
  });
});

describe("parseLayout", () => {
  it("keeps a valid layout", () => {
    expect(parseLayout({ height: "half", width: 3 }, "chart")).toEqual({
      height: "half",
      width: 3,
    });
  });

  it("keeps a quarter height, and an older URL with half or full keeps working", () => {
    expect(parseLayout({ height: "quarter", width: 2 }, "count")).toEqual({
      height: "quarter",
      width: 2,
    });
    expect(parseLayout({ height: "full", width: 1 }, "count")).toEqual({
      height: "full",
      width: 1,
    });
  });

  it.each([
    ["missing", undefined],
    ["null", null],
    ["a string", "full"],
    ["an unknown height", { height: "tall", width: 1 }],
    ["a width of 0", { height: "full", width: 0 }],
    ["a width of 4", { height: "full", width: 4 }],
    ["a width that is a string", { height: "full", width: "2" }],
    ["a missing width", { height: "full" }],
  ])("gives the default of the kind when the layout is %s", (_, bad) => {
    expect(parseLayout(bad, "pivot")).toEqual({ height: "full", width: 2 });
    expect(parseLayout(bad, "chart")).toEqual({ height: "full", width: 1 });
  });
});

describe("parsePanels with a layout", () => {
  it("keeps the layout of each panel", () => {
    expect(parsePanels([chart, pivot])).toEqual([chart, pivot]);
  });

  it("gives a panel from an older URL, without layout, the default of its kind", () => {
    const { layout: _chart, ...oldChart } = chart;
    const { layout: _pivot, ...oldPivot } = pivot;
    expect(
      parsePanels([oldChart, oldPivot]).map((panel) => panel.layout)
    ).toEqual([
      { height: "full", width: 1 },
      { height: "full", width: 2 },
    ]);
  });

  it("gives a count tile without or with an invalid layout quarter height and 1 column", () => {
    const { layout: _, ...bare } = count;
    expect(
      parsePanels([
        bare,
        { ...count, layout: { height: "full", width: 9 } },
      ]).map((panel) => panel.layout)
    ).toEqual([
      { height: "quarter", width: 1 },
      { height: "quarter", width: 1 },
    ]);
  });

  it("gives a panel with an invalid layout the default of its kind", () => {
    expect(
      parsePanels([{ ...pivot, layout: { height: "full", width: 9 } }])[0]
        ?.layout
    ).toEqual({ height: "full", width: 2 });
  });
});

describe("movePanel", () => {
  const ids = (panels: { id: string }[]) => panels.map((panel) => panel.id);
  const list = [{ id: "a" }, { id: "b" }, { id: "c" }];

  it.each([
    ["a", 2, ["b", "c", "a"]],
    ["c", 0, ["c", "a", "b"]],
    ["b", 0, ["b", "a", "c"]],
    ["a", 1, ["b", "a", "c"]],
    ["a", 0, ["a", "b", "c"]],
  ])("puts %s at position %i", (id, to, expected) => {
    expect(ids(movePanel(list, id, to))).toEqual(expected);
  });

  it("leaves the list as it is when the id is unknown or the position is outside", () => {
    expect(movePanel(list, "x", 0)).toEqual(list);
    expect(movePanel(list, "a", 3)).toEqual(list);
    expect(movePanel(list, "a", -1)).toEqual(list);
  });
});
