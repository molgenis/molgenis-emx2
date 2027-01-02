import { describe, expect, it } from "vitest";
import {
  defaultLayout,
  movePanel,
  newPanelLayout,
  parseLayout,
} from "../../../../app/components/dashboard/layout";
import { parsePanels } from "../../../../app/components/dashboard/panel";

const chart = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  selected: [],
  layout: { height: 2, width: 3 },
};
const pivot = {
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }],
  selected: { rows: [], columns: [] },
  layout: { height: 4, width: 1 },
};

const count = {
  id: "p3",
  kind: "count",
  path: ["subpopulations"],
  layout: { height: 4, width: 3 },
};

describe("the default layout of a panel kind", () => {
  it("is a chart 4 rows and 1 column, a pivot table 4 rows and 2 columns, a count tile 1 row and 1 column", () => {
    expect(defaultLayout("chart")).toEqual({ height: 4, width: 1 });
    expect(defaultLayout("pivot")).toEqual({ height: 4, width: 2 });
    expect(defaultLayout("count")).toEqual({ height: 1, width: 1 });
  });
});

describe("parseLayout", () => {
  it("keeps a valid layout", () => {
    expect(parseLayout({ height: 2, width: 3 }, "chart")).toEqual({
      height: 2,
      width: 3,
    });
  });

  it.each([1, 2, 3, 4] as const)("keeps a height of %s rows", (height) => {
    expect(parseLayout({ height, width: 2 }, "count")).toEqual({
      height,
      width: 2,
    });
  });

  it.each([
    ["missing", undefined],
    ["null", null],
    ["a string", "full"],
    ["an unknown height", { height: "tall", width: 1 }],
    ["the old name full", { height: "full", width: 1 }],
    ["a height of 0", { height: 0, width: 1 }],
    ["a height of 5", { height: 5, width: 1 }],
    ["a height of 1.5", { height: 1.5, width: 1 }],
    ["a height that is a string", { height: "2", width: 1 }],
    ["a width of 0", { height: 4, width: 0 }],
    ["a width of 4", { height: 4, width: 4 }],
    ["a width that is a string", { height: 4, width: "2" }],
    ["a missing width", { height: 4 }],
  ])("gives the default of the kind when the layout is %s", (_, bad) => {
    expect(parseLayout(bad, "pivot")).toEqual({ height: 4, width: 2 });
    expect(parseLayout(bad, "chart")).toEqual({ height: 4, width: 1 });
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
      { height: 4, width: 1 },
      { height: 4, width: 2 },
    ]);
  });

  it("gives a count tile without or with an invalid layout 1 row and 1 column", () => {
    const { layout: _, ...bare } = count;
    expect(
      parsePanels([bare, { ...count, layout: { height: 4, width: 9 } }]).map(
        (panel) => panel.layout
      )
    ).toEqual([
      { height: 1, width: 1 },
      { height: 1, width: 1 },
    ]);
  });

  it("gives a panel with an invalid layout the default of its kind", () => {
    expect(
      parsePanels([{ ...pivot, layout: { height: 4, width: 9 } }])[0]?.layout
    ).toEqual({ height: 4, width: 2 });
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

describe("newPanelLayout", () => {
  it("starts a new table as square as a new chart, and a count tile at one cell", () => {
    expect(newPanelLayout("pivot")).toEqual({ height: 2, width: 1 });
    expect(newPanelLayout("count")).toEqual({ height: 1, width: 1 });
  });
});
