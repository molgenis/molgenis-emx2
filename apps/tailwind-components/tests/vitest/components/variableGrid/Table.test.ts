import { enableAutoUnmount, mount } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import { nextTick } from "vue";
import Table from "../../../../app/components/variableGrid/Table.vue";
import { cellKey } from "../../../../app/utils/variableGrid/cellKey";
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
const collectionEvents = [{ name: "E1" }, { name: "E2" }];
const counted = (n: number): Exclude<Count, { kind: "noData" }> => ({
  kind: "count",
  n,
});
const row = (cells: Record<string, Count>) => new Map(Object.entries(cells));
const key = (name: string, collectionEvent: string) =>
  cellKey({ variable: { table: "Shop", name }, collectionEvent });
const vKey = (name: string) => JSON.stringify({ table: "Shop", name });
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
      topics,
      collectionEvents,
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
const rowCells = (grid: Grid, index: number) =>
  grid.findAll("tr")[index]!.findAll("th,td");

describe("variable grid table", () => {
  it("shows the total, the variable count and a count per cell", () => {
    const grid = mountGrid();
    expect(grid.text()).toContain("3 variables found");
    expect(grid.text()).toContain("100");
    expect(rowCells(grid, 3).map((c) => c.text())).toEqual([
      "v1",
      "10",
      "<threshold",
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

    const [name] = rowCells(grid, 3);
    (name!.element as HTMLElement).focus();
    await name!.trigger("keydown", { key: "ArrowRight" });
    await nextTick();
    const first = rowCells(grid, 3)[1]!;
    expect(document.activeElement).toBe(first.element);
    expect(first.attributes("tabindex")).toBe("0");
    expect(grid.findAll('[tabindex="0"]')).toHaveLength(1);

    await first.trigger("keydown", { key: " " });
    expect(lastSelection(grid)).toEqual([key("v1", "E1")]);

    await first.trigger("keydown", { key: "ArrowDown" });
    await nextTick();
    expect(document.activeElement).toBe(rowCells(grid, 4)[1]!.element);
  });
});
