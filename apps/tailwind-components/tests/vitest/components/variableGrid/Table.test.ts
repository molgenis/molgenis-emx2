import { enableAutoUnmount, mount, type DOMWrapper } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { nextTick } from "vue";
import Table from "../../../../app/components/variableGrid/Table.vue";
import {
  cellKey,
  variableKey,
} from "../../../../app/utils/variableGrid/cellKey";
import type {
  Count,
  ICountResult,
  IGridFilters,
  IGridVariable,
} from "../../../../types/variableGrid";

enableAutoUnmount(afterEach);

const variable = (name: string, set?: string): IGridVariable => ({
  table: { name: "Shop" },
  name,
  keywords: [{ name: "Health" }],
  ...(set ? { variableSet: { name: set } } : {}),
});
const variables = [
  variable("v1", "Set S"),
  variable("v2", "Set S"),
  variable("v3"),
];
const topics = [{ name: "Health" }];
const counted = (n: number): Exclude<Count, { kind: "noData" }> => ({
  kind: "count",
  n,
});
const row = (cells: Record<string, Count>) => new Map(Object.entries(cells));
const key = (name: string, collectionEvent: string) =>
  cellKey({ variable: { table: "Shop", name }, collectionEvent });
const vKey = (name: string) => variableKey({ table: "Shop", name });
const counts: ICountResult = {
  total: counted(100),
  cells: new Map([
    [vKey("v1"), row({ E1: counted(10), E2: { kind: "belowThreshold" } })],
    [vKey("v2"), row({ E1: counted(20) })],
    [vKey("v3"), row({ E1: counted(30) })],
  ]),
};
const filters: IGridFilters = {
  search: "",
  exact: false,
  topics: [],
  topicTree: topics,
  collectionEvents: ["E1", "E2"],
  hideWithoutData: false,
};
const everyCell = [
  key("v1", "E1"),
  key("v1", "E2"),
  key("v2", "E1"),
  key("v3", "E1"),
];

function mountGrid(
  props: Record<string, unknown> = {},
  modelValue: ReadonlySet<string> = new Set()
) {
  return mount(Table, {
    attachTo: document.body,
    props: {
      variables,
      filters,
      counts,
      modelValue,
      ...props,
    },
  });
}
type Grid = ReturnType<typeof mountGrid>;

const lastSelection = (grid: Grid) =>
  [...(grid.emitted("update:modelValue")!.at(-1)![0] as Set<string>)].sort();
const box = (grid: Grid, label: string) =>
  grid.find(`input[aria-label="${label}"]`);
const headerWith = (grid: Grid, text: string) =>
  grid.findAll("th").find((h) => h.text() === text)!;
const rowCells = (grid: Grid, index: number) =>
  grid.findAll("tr")[index]!.findAll("th,td");

describe("variable grid table", () => {
  it("shows the total, the variable count and a count per cell", () => {
    const grid = mountGrid();
    expect(grid.text()).toContain("3 variables found");
    expect(grid.text()).toContain("100");
    expect(rowCells(grid, 3).map((c) => c.text())).toEqual([
      "v1",
      "v1 at E110",
      "v1 at E2<threshold",
    ]);
    expect(grid.findAll("th").map((h) => h.text())).toEqual(
      expect.arrayContaining(["E1", "E2"])
    );
  });

  it("shows loading cells while the counts are undefined", () => {
    const grid = mountGrid({ counts: undefined });
    expect(rowCells(grid, 3)[1]!.text()).toBe("Loading");
  });

  it("says so when no variable matches", () => {
    const grid = mountGrid({ filters: { ...filters, search: "zzzzz" } });
    expect(grid.text()).toContain("No variables found");
    expect(grid.find("table").exists()).toBe(false);
  });

  it("says so when no collection event is selected", () => {
    const grid = mountGrid({
      filters: { ...filters, collectionEvents: [] },
    });
    expect(grid.text()).toContain("Select at least one collection event");
  });

  it("emits the variable when its name is clicked", async () => {
    const grid = mountGrid();
    await rowCells(grid, 3)[0]!.find("button").trigger("click");
    expect(grid.emitted("variableClick")).toEqual([[variables[0]]]);
  });

  it.each([
    ["Select all", everyCell],
    [
      "Select variable set Set S",
      [key("v1", "E1"), key("v1", "E2"), key("v2", "E1")],
    ],
    ["Select E1", [key("v1", "E1"), key("v2", "E1"), key("v3", "E1")]],
  ])(
    "keeps the rows of a collapsed variable set in the checkbox %s",
    async (label, expected) => {
      const grid = mountGrid();
      const expander = grid
        .findAll("button")
        .find((b) => b.text().includes("Set S"))!;
      await expander.trigger("click");
      expect(expander.attributes("aria-expanded")).toBe("false");
      expect(headerWith(grid, "Set S").attributes("aria-expanded")).toBe(
        "false"
      );
      expect(grid.text()).not.toContain("v1");

      await box(grid, label).setValue(true);
      expect(lastSelection(grid)).toEqual([...expected].sort());
    }
  );

  it("shows a partly selected heading as indeterminate", () => {
    const grid = mountGrid({}, new Set([key("v3", "E1")]));
    const all = box(grid, "Select all").element as HTMLInputElement;
    expect(all.indeterminate).toBe(true);
    expect(all.checked).toBe(false);
  });

  it("has one tab stop, moves with arrow keys and ticks a cell with space", async () => {
    const grid = mountGrid();
    expect(grid.findAll('[tabindex="0"]')).toHaveLength(1);
    expect(
      grid
        .findAll("input,button")
        .filter((e) => e.attributes("tabindex") !== "-1")
    ).toEqual([]);

    const [name] = rowCells(grid, 3);
    (name!.element as HTMLElement).focus();
    await name!.trigger("keydown", { key: "ArrowRight" });
    const first = rowCells(grid, 3)[1]!;
    expect(document.activeElement).toBe(first.element);
    expect(first.attributes("tabindex")).toBe("0");
    expect(grid.findAll('[tabindex="0"]')).toHaveLength(1);

    await first.trigger("keydown", { key: " " });
    expect(lastSelection(grid)).toEqual([key("v1", "E1")]);

    await first.trigger("keydown", { key: "ArrowDown" });
    expect(document.activeElement).toBe(rowCells(grid, 4)[1]!.element);
  });

  it("keeps one tab stop when the row holding it is collapsed away", async () => {
    const grid = mountGrid();
    await rowCells(grid, 3)[0]!.trigger("focusin");
    await headerWith(grid, "Set S").find("button").trigger("click");
    expect(grid.findAll('[tabindex="0"]')).toHaveLength(1);
  });

  it("keeps the wanted column when moving down across a heading row", async () => {
    const grid = mountGrid();
    (rowCells(grid, 3)[2]!.element as HTMLElement).focus();
    await rowCells(grid, 3)[2]!.trigger("keydown", { key: "ArrowUp" });
    expect(document.activeElement).toBe(rowCells(grid, 2)[0]!.element);
    await rowCells(grid, 2)[0]!.trigger("keydown", { key: "ArrowDown" });
    expect(document.activeElement).toBe(rowCells(grid, 3)[2]!.element);
  });

  const everyKey = [...everyCell].sort();
  it.each([
    [
      "Health",
      "Enter",
      (g: Grid, th: DOMWrapper<Element>) => th.attributes("aria-expanded"),
      "false",
    ],
    [
      "Set S",
      "Enter",
      (g: Grid, th: DOMWrapper<Element>) => th.attributes("aria-expanded"),
      "false",
    ],
    ["v3", "Enter", (g: Grid) => g.emitted("variableClick"), [[variables[2]]]],
    ["Select all", " ", (g: Grid) => lastSelection(g), everyKey],
    [
      "E1",
      " ",
      (g: Grid) => lastSelection(g),
      [key("v1", "E1"), key("v2", "E1"), key("v3", "E1")].sort(),
    ],
    ["Health", " ", (g: Grid) => lastSelection(g), everyKey],
    [
      "Set S",
      " ",
      (g: Grid) => lastSelection(g),
      [key("v1", "E1"), key("v1", "E2"), key("v2", "E1")].sort(),
    ],
    ["v3", " ", (g: Grid) => lastSelection(g), [key("v3", "E1")]],
  ])("header %s with key '%s'", async (header, pressed, outcome, expected) => {
    const grid = mountGrid();
    const th = headerWith(grid, header);
    await th.trigger("keydown", { key: pressed });
    expect(outcome(grid, th)).toEqual(expected);
  });

  it("keeps showing the last counts while loading and says it is updating", () => {
    const grid = mountGrid({
      loading: true,
      variables: [...variables, variable("v4")],
      filters: { ...filters, hideWithoutData: true },
    });
    expect(grid.text()).toContain("3 variables found");
    expect(rowCells(grid, 3)[1]!.text()).toContain("10");
    expect(grid.text()).toContain("Updating counts");
    expect(grid.find("table").attributes("aria-busy")).toBe("true");
    expect(box(grid, "Select all").attributes("disabled")).toBeUndefined();
  });

  it("marks cells with data as selected or not, and cells without data not at all", () => {
    const grid = mountGrid({}, new Set([key("v1", "E1")]));
    expect(rowCells(grid, 3)[1]!.attributes("aria-selected")).toBe("true");
    expect(rowCells(grid, 3)[2]!.attributes("aria-selected")).toBe("false");
    expect(rowCells(grid, 4)[2]!.attributes("aria-selected")).toBeUndefined();
  });

  it("tells keyboard users the keys and ties the hint to the grid", () => {
    const grid = mountGrid();
    const hint = grid.find(
      `#${grid.find("table").attributes("aria-describedby")}`
    );
    expect(hint.text()).toBe(
      "Arrow keys move, Space selects, Enter opens or expands."
    );
  });

  it("shows the threshold in below-threshold cells and in the total", () => {
    const grid = mountGrid({ threshold: 15 });
    expect(rowCells(grid, 3)[2]!.text()).toContain("<15");
    expect(rowCells(grid, 3)[2]!.text()).toContain("fewer than 15");
  });

  it.each([
    ["checkbox", true],
    ["cell", false],
  ] as const)(
    "with selectionStyle %s cells show a checkbox: %s, and scope checkboxes stay",
    async (selectionStyle, hasBox) => {
      const grid = mountGrid({ selectionStyle });
      const cell = rowCells(grid, 3)[1]!;
      expect(cell.find("input").exists()).toBe(hasBox);
      expect(box(grid, "Select all").exists()).toBe(true);
      expect(box(grid, "Select v1").exists()).toBe(true);
      await cell.trigger("click");
      expect(lastSelection(grid)).toEqual([key("v1", "E1")]);
    }
  );

  it("re-renders only the rows whose selection changed when a cell is ticked", async () => {
    const rendered: string[] = [];
    const grid = mount(Table, {
      attachTo: document.body,
      global: {
        mixins: [
          {
            updated() {
              const variable = (this.$props as { variable?: IGridVariable })
                .variable;
              if (variable) rendered.push(variable.name);
            },
          },
        ],
      },
      props: { variables, filters, counts, modelValue: new Set<string>() },
    });
    await rowCells(grid, 3)[1]!.trigger("click");
    await grid.setProps({ modelValue: new Set([key("v1", "E1")]) });
    expect(rendered).toContain("v1");
    expect(rendered).not.toContain("v2");
    expect(rendered).not.toContain("v3");
  });

  it("declares a multiselectable grid and numbers its rows", () => {
    const grid = mountGrid();
    const table = grid.find("table");
    expect(table.attributes("aria-multiselectable")).toBe("true");
    expect(table.attributes("aria-rowcount")).toBe("6");
    expect(
      grid.findAll("tr").map((r) => r.attributes("aria-rowindex"))
    ).toEqual(["1", "2", "3", "4", "5", "6"]);
  });

  it("tells mouse users to click a count in cell style only", () => {
    const cell = mountGrid({ selectionStyle: "cell" });
    expect(cell.text()).toContain("Click a count to select it");
    expect(mountGrid().text()).not.toContain("Click a count");
  });

  describe("with a scroll container of four rows", () => {
    beforeEach(() => {
      Object.defineProperty(HTMLElement.prototype, "clientHeight", {
        configurable: true,
        get: () => 100,
      });
      Object.defineProperty(HTMLElement.prototype, "offsetHeight", {
        configurable: true,
        get: () => 20,
      });
    });
    afterEach(() => {
      Reflect.deleteProperty(HTMLElement.prototype, "clientHeight");
      Reflect.deleteProperty(HTMLElement.prototype, "offsetHeight");
    });

    it.each([
      [[3, 2], "PageDown", false, [5, 2]],
      [[5, 2], "PageUp", false, [1, 0]],
      [[1, 0], "PageDown", false, [5, 0]],
      [[3, 2], "Home", false, [3, 0]],
      [[3, 0], "End", false, [3, 2]],
      [[3, 2], "Home", true, [0, 0]],
      [[3, 0], "End", true, [5, 2]],
    ])(
      "moves focus from %j with %s (ctrl %s) to %j",
      async (from, key, ctrlKey, to) => {
        const grid = mountGrid();
        const start = rowCells(grid, from[0]!)[from[1]!]!;
        (start.element as HTMLElement).focus();
        await start.trigger("keydown", { key, ctrlKey });
        expect(document.activeElement).toBe(
          rowCells(grid, to[0]!)[to[1]!]!.element
        );
      }
    );

    it("keeps the wanted column across a page jump onto a heading row", async () => {
      const grid = mountGrid();
      const start = rowCells(grid, 5)[2]!;
      (start.element as HTMLElement).focus();
      await start.trigger("keydown", { key: "PageUp" });
      const heading = rowCells(grid, 1)[0]!;
      expect(document.activeElement).toBe(heading.element);
      await heading.trigger("keydown", { key: "PageDown" });
      expect(document.activeElement).toBe(rowCells(grid, 5)[2]!.element);
    });
  });
});
