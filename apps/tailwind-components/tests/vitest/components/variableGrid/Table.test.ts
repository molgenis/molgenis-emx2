import {
  enableAutoUnmount,
  flushPromises,
  mount,
  type DOMWrapper,
} from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { computed, defineComponent, nextTick, ref } from "vue";
import StatusLine from "../../../../app/components/variableGrid/StatusLine.vue";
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

const frames: FrameRequestCallback[] = [];
const runFrames = () => {
  while (frames.length) frames.shift()!(0);
};
const heldFrames = () =>
  vi.stubGlobal("requestAnimationFrame", (cb: FrameRequestCallback) => {
    frames.push(cb);
    return frames.length;
  });
beforeEach(() => {
  frames.length = 0;
  vi.stubGlobal("requestAnimationFrame", (cb: FrameRequestCallback) => {
    cb(0);
    return 0;
  });
});
afterEach(() => vi.unstubAllGlobals());

const rowName = (h: DOMWrapper<Element>) => {
  const identifier = h.find(".font-mono");
  return identifier.exists() ? identifier.text() : h.text();
};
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

async function mountGrid(
  props: Record<string, unknown> = {},
  modelValue: ReadonlySet<string> = new Set(),
  open: string | false = "Health"
) {
  const grid = mount(Table, {
    attachTo: document.body,
    props: {
      variables,
      filters,
      counts,
      modelValue,
      ...props,
    },
  });
  if (open) await openTopic(grid, open);
  return grid;
}
type Grid = ReturnType<typeof mount<typeof Table>>;
async function openTopic(grid: Grid, topic: string) {
  const button = grid.findAll("button").find((b) => b.text() === topic);
  if (button?.attributes("aria-expanded") === "true") return;
  await button?.trigger("click");
}

const lastSelection = (grid: Grid) =>
  [...(grid.emitted("update:modelValue")!.at(-1)![0] as Set<string>)].sort();
const box = (grid: Grid, label: string) =>
  grid.find(`input[aria-label^="${label}"]`);
const headerWith = (grid: Grid, text: string) =>
  grid.findAll("th").find((h) => h.text().startsWith(text))!;
const rowCells = (grid: Grid, index: number) =>
  grid.findAll("tr")[index]!.findAll("th,td");

const NO_COUNT = /\s*· \d+ variables?/;
describe("variable grid table", () => {
  it("shows the total, the variable count and a count per cell", async () => {
    const grid = await mountGrid();
    expect(grid.text()).toContain("3 variables found");
    expect(grid.text()).toContain("100");
    expect(rowCells(grid, 3).map((c) => c.text())).toEqual([
      "v1",
      "v1 at E110",
      "v1 at E2<threshold",
      "",
    ]);
    expect(grid.findAll("th").map((h) => h.text())).toEqual(
      expect.arrayContaining([
        expect.stringMatching(/^E1/),
        expect.stringMatching(/^E2/),
      ])
    );
  });

  it("shows loading cells while the counts are undefined", async () => {
    const grid = await mountGrid({ counts: undefined });
    expect(rowCells(grid, 3)[1]!.text()).toBe("Loading");
  });

  it("says so when no variable matches", async () => {
    const grid = await mountGrid({ filters: { ...filters, search: "zzzzz" } });
    expect(grid.text()).toContain("No variables found");
    expect(grid.find("table").exists()).toBe(false);
  });

  it("leaves the empty message to the status line under hideStatus", async () => {
    const grid = await mountGrid({
      hideStatus: true,
      filters: { ...filters, search: "zzzzz" },
    });
    expect(grid.text()).not.toContain("No variables found");
    expect(grid.find("table").exists()).toBe(true);
  });

  it("lets the status line undo selected only and search, and brings the rows back", async () => {
    const Harness = defineComponent({
      components: { Table, StatusLine },
      setup() {
        const selectedOnly = ref<ReadonlySet<string> | undefined>(new Set());
        const search = ref("zzzzz");
        return {
          grid: ref<InstanceType<typeof Table>>(),
          selectedOnly,
          search,
          selection: ref<ReadonlySet<string>>(new Set()),
          variables,
          counts,
          pageFilters: computed(() => ({
            ...filters,
            search: search.value,
            selectedOnly: selectedOnly.value,
          })),
        };
      },
      template: `<Table ref="grid" v-model="selection" hideStatus :variables="variables" :counts="counts"
          :filters="pageFilters" />
        <StatusLine v-if="grid" :status="grid.status"
          @showAll="selectedOnly = undefined" @clearSearch="search = ''" />`,
    });
    const page = mount(Harness, { attachTo: document.body });
    await nextTick();
    const line = () => page.find("[role=status]").text().replace(/\s+/g, " ");
    expect(line()).toContain("0 variables found");
    expect(line()).toContain("Selected only (show all)");
    expect(line()).toContain('Search "zzzzz" (clear)');
    const link = (text: string) =>
      page.findAll("button").find((b) => b.text() === text)!;
    await link("(clear)").trigger("click");
    await link("(show all)").trigger("click");
    expect(line()).toContain("3 variables found");
    expect(line()).not.toContain("Selected only");
    expect(page.text()).toContain("v1");
  });

  it("says so when no collection event is selected", async () => {
    const grid = await mountGrid({
      filters: { ...filters, collectionEvents: [] },
    });
    expect(grid.text()).toContain("Select at least one collection event");
  });

  it("emits the variable when its name is clicked", async () => {
    const grid = await mountGrid();
    await rowCells(grid, 3)[0]!.find("button").trigger("click");
    expect(grid.emitted("variableClick")).toEqual([[variables[0]]]);
  });

  it("shows the found and participants line at the top unless hideStatus is set", async () => {
    const shown = await mountGrid();
    const hidden = await mountGrid({ hideStatus: true });
    expect(shown.text()).toContain("variables found");
    expect(hidden.text()).not.toContain("variables found");
  });

  describe("exposed status and heading slot", () => {
    const readStatus = async (hideWithoutData: boolean) => {
      const Harness = defineComponent({
        components: { Table },
        setup: () => ({
          grid: ref<InstanceType<typeof Table>>(),
          tableProps: {
            variables: [...variables, variable("v4")],
            filters: { ...filters, hideWithoutData },
            counts,
            modelValue: new Set<string>(),
          },
        }),
        template:
          '<Table ref="grid" v-bind="tableProps" /><p data-s>{{ grid?.status.hidden }}|{{ grid?.status.showingAll }}</p>',
      });
      const harness = mount(Harness, { attachTo: document.body });
      await nextTick();
      return harness.find("[data-s]").text();
    };

    it.each([
      [true, "1|false"],
      [false, "1|true"],
    ])(
      "counts variables without data when hideWithoutData is %s",
      async (hide, expected) => {
        expect(await readStatus(hide)).toBe(expected);
      }
    );

    it("shows the heading-end slot at the right end of the top heading only", async () => {
      const grid = mount(Table, {
        attachTo: document.body,
        props: {
          variables,
          filters,
          counts,
          modelValue: new Set<string>(),
          mainTopics: true,
          pageScroll: true,
          topicBar: "stack",
        },
        slots: { headingEnd: "<span data-end>selected only</span>" },
      });
      expect(grid.findAll("[data-end]")).toHaveLength(1);
      expect(
        grid.find("[data-end]").element.closest("[data-stack-topic]")
      ).not.toBeNull();
    });
  });

  describe("a variable set as a parent variable row", () => {
    const setRow = (grid: Grid) => rowCells(grid, 2);
    const setCell = (grid: Grid, col: number) => setRow(grid)[col]!;

    it("is a row with a chevron, its name, its variable count and a details button", async () => {
      const grid = await mountGrid();
      const [name] = setRow(grid);
      expect(name!.text()).toContain("Set S");
      expect(name!.text()).toContain("2 variables");
      expect(name!.find('button[aria-expanded="true"]').exists()).toBe(true);
      expect(name!.find('button[aria-label="Details of Set S"]').exists()).toBe(
        true
      );
    });

    it("shows per event the highest count of its variables, never below one of them", async () => {
      const grid = await mountGrid();
      expect(setCell(grid, 1).text()).toBe("Set S at E120");
      expect(setCell(grid, 2).text()).toBe("Set S at E2<threshold");
    });

    it("leaves a cell empty when none of its variables has data", async () => {
      const grid = await mountGrid({
        filters: { ...filters, collectionEvents: ["E1", "E3"] },
      });
      expect(setCell(grid, 2).attributes("aria-selected")).toBeUndefined();
    });

    it.each([
      ["nothing selected", [], "false"],
      ["some of its variables selected", [key("v1", "E1")], "mixed"],
      [
        "all of its variables with data selected",
        [key("v1", "E1"), key("v2", "E1")],
        "true",
      ],
    ])("cell state with %s", async (_case, selected, expected) => {
      const grid = await mountGrid({}, new Set(selected));
      expect(setCell(grid, 1).attributes("aria-selected")).toBe(expected);
    });

    it("selects its variables that have data in that event when the cell is clicked", async () => {
      const grid = await mountGrid();
      await setCell(grid, 1).trigger("click");
      expect(lastSelection(grid)).toEqual(
        [key("v1", "E1"), key("v2", "E1")].sort()
      );
    });

    it("lists its variables as normal rows under it, and hides them on collapse while keeping the selection", async () => {
      const grid = await mountGrid({}, new Set([key("v1", "E1")]));
      expect(rowName(rowCells(grid, 3)[0]!)).toBe("v1");
      await setRow(grid)[0]!.find("button").trigger("click");
      expect(grid.text()).not.toContain("v1");
      expect(setCell(grid, 1).attributes("aria-selected")).toBe("mixed");
    });

    it("opens its details with Shift+Enter on the row heading", async () => {
      const grid = await mountGrid();
      await setCell(grid, 0).trigger("keydown", {
        key: "Enter",
        shiftKey: true,
      });
      expect(grid.emitted("setClick")).toEqual([["Set S"]]);
      expect(setCell(grid, 0).attributes("aria-expanded")).toBe("true");
    });

    it("asks for its details through an event", async () => {
      const grid = await mountGrid();
      await setRow(grid)[0]!
        .find('button[aria-label="Details of Set S"]')
        .trigger("click");
      expect(grid.emitted("setClick")).toEqual([["Set S"]]);
    });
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
      const grid = await mountGrid();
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

  it("limits the column checkbox to the rows that the search leaves", async () => {
    const grid = await mountGrid({
      variables: variables.map((v) => ({
        ...v,
        label: v.name === "v1" ? "Alpha" : "Beta",
      })),
    });
    await grid.setProps({ filters: { ...filters, search: "alp" } });
    const column = box(grid, "Select E1");
    expect(column.attributes("aria-label")).toBe("Select E1 (1 cells)");
    await column.setValue(true);
    expect(lastSelection(grid)).toEqual([key("v1", "E1")]);
  });

  it("shows a partly selected heading as indeterminate", async () => {
    const grid = await mountGrid({}, new Set([key("v3", "E1")]));
    const all = box(grid, "Select all").element as HTMLInputElement;
    expect(all.indeterminate).toBe(true);
    expect(all.checked).toBe(false);
  });

  it("has one tab stop, moves with arrow keys and ticks a cell with space", async () => {
    const grid = await mountGrid();
    expect(grid.findAll('[tabindex="0"]')).toHaveLength(1);
    expect(
      grid
        .find("table")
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
    const grid = await mountGrid();
    await rowCells(grid, 3)[0]!.trigger("focusin");
    await headerWith(grid, "Set S").find("button").trigger("click");
    expect(grid.findAll('[tabindex="0"]')).toHaveLength(1);
  });

  it("keeps the wanted column when moving down across a heading row", async () => {
    const grid = await mountGrid();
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
    const grid = await mountGrid();
    const th = headerWith(grid, header);
    await th.trigger("keydown", { key: pressed });
    expect(outcome(grid, th)).toEqual(expected);
  });

  it("keeps showing the last counts while loading and says it is updating", async () => {
    const grid = await mountGrid({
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

  it("marks cells with data as selected or not, and cells without data not at all", async () => {
    const grid = await mountGrid({}, new Set([key("v1", "E1")]));
    expect(rowCells(grid, 3)[1]!.attributes("aria-selected")).toBe("true");
    expect(rowCells(grid, 3)[2]!.attributes("aria-selected")).toBe("false");
    expect(rowCells(grid, 4)[2]!.attributes("aria-selected")).toBeUndefined();
  });

  it("tells keyboard users the keys and ties the hint to the grid", async () => {
    const grid = await mountGrid();
    const hint = grid.find(
      `#${grid.find("table").attributes("aria-describedby")}`
    );
    expect(hint.text()).toBe(
      "Arrow keys move, Space selects, Enter opens or expands, Shift and Enter show the details of a variable set."
    );
  });

  it("shows the threshold in below-threshold cells and in the total", async () => {
    const grid = await mountGrid({ threshold: 15 });
    expect(rowCells(grid, 3)[2]!.text()).toContain("<15");
    expect(rowCells(grid, 3)[2]!.text()).toContain("fewer than 15");
  });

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
    await openTopic(grid, "Health");
    rendered.length = 0;
    await rowCells(grid, 3)[1]!.trigger("click");
    await grid.setProps({ modelValue: new Set([key("v1", "E1")]) });
    expect(rendered).toContain("v1");
    expect(rendered).not.toContain("v2");
    expect(rendered).not.toContain("v3");
  });

  it("declares a multiselectable grid and numbers its rows", async () => {
    const grid = await mountGrid();
    const table = grid.find("table");
    expect(table.attributes("aria-multiselectable")).toBe("true");
    expect(table.attributes("aria-rowcount")).toBe("6");
    expect(
      grid.findAll("tr").map((r) => r.attributes("aria-rowindex"))
    ).toEqual(["1", "2", "3", "4", "5", "6"]);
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
        const grid = await mountGrid();
        const start = rowCells(grid, from[0]!)[from[1]!]!;
        (start.element as HTMLElement).focus();
        await start.trigger("keydown", { key, ctrlKey });
        expect(document.activeElement).toBe(
          rowCells(grid, to[0]!)[to[1]!]!.element
        );
      }
    );

    it("keeps the wanted column across a page jump onto a heading row", async () => {
      const grid = await mountGrid();
      const start = rowCells(grid, 5)[2]!;
      (start.element as HTMLElement).focus();
      await start.trigger("keydown", { key: "PageUp" });
      const heading = rowCells(grid, 1)[0]!;
      expect(document.activeElement).toBe(heading.element);
      await heading.trigger("keydown", { key: "PageDown" });
      expect(document.activeElement).toBe(rowCells(grid, 5)[2]!.element);
    });
  });

  describe("grid size", () => {
    const setViewport = (width: number, height: number) => {
      Object.defineProperty(window, "innerWidth", {
        configurable: true,
        value: width,
      });
      Object.defineProperty(window, "innerHeight", {
        configurable: true,
        value: height,
      });
    };
    afterEach(() => {
      Reflect.deleteProperty(window, "innerWidth");
      Object.defineProperty(window, "innerHeight", {
        configurable: true,
        value: 768,
      });
      vi.restoreAllMocks();
    });

    it.each([
      [
        "a desktop screen fills down to the viewport bottom",
        1280,
        900,
        140,
        "760px",
      ],
      ["a low viewport keeps a usable minimum", 1280, 300, 140, "240px"],
      ["a phone fills down to the viewport bottom too", 390, 844, 140, "704px"],
    ])("%s", async (_case, width, height, top, expected) => {
      setViewport(width, height);
      vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockReturnValue({
        top,
      } as DOMRect);
      const grid = await mountGrid();
      const wrap = grid.find<HTMLElement>("div.overflow-auto");
      expect(wrap.element.style.maxHeight).toBe(expected);
    });

    it("recomputes when the window resizes", async () => {
      setViewport(1280, 900);
      vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockReturnValue({
        top: 100,
      } as DOMRect);
      const grid = await mountGrid();
      setViewport(1280, 700);
      window.dispatchEvent(new Event("resize"));
      const wrap = grid.find<HTMLElement>("div.overflow-auto");
      expect(wrap.element.style.maxHeight).toBe("600px");
    });
  });

  describe("with many rows", () => {
    const many = Array.from({ length: 300 }, (_, i) => variable(`m${i}`));
    const manyCounts: ICountResult = {
      total: counted(100),
      cells: new Map(
        many.map((v) => [vKey(v.name), row({ E1: counted(5), E2: counted(6) })])
      ),
    };
    beforeEach(() => {
      Object.defineProperty(HTMLElement.prototype, "clientHeight", {
        configurable: true,
        get: () => 480,
      });
    });
    afterEach(() => {
      Reflect.deleteProperty(HTMLElement.prototype, "clientHeight");
    });
    const mountMany = () => mountGrid({ variables: many, counts: manyCounts });
    const rowIndexes = (grid: Grid) =>
      grid
        .findAll("tbody tr[aria-rowindex]")
        .map((r) => Number(r.attributes("aria-rowindex")));

    it("renders only the rows in view and keeps the full row count", async () => {
      const grid = await mountMany();
      expect(rowIndexes(grid).length).toBeLessThan(40);
      expect(rowIndexes(grid)[0]).toBe(2);
      expect(grid.find("table").attributes("aria-rowcount")).toBe("302");
    });

    it("renders the rows around the scroll position with their real index", async () => {
      const grid = await mountMany();
      const wrap = grid.find("div.overflow-auto");
      (wrap.element as HTMLElement).scrollTop = 48 * 150;
      await wrap.trigger("scroll");
      const indexes = rowIndexes(grid);
      expect(indexes.length).toBeLessThan(40);
      expect(indexes).toContain(152);
      expect(indexes).not.toContain(2);
    });

    it("moves focus to a row outside the window and renders it", async () => {
      const grid = await mountMany();
      const start = rowCells(grid, 3)[1]!;
      (start.element as HTMLElement).focus();
      await start.trigger("keydown", { key: "End", ctrlKey: true });
      await nextTick();
      const active = document.activeElement as HTMLElement;
      expect(active.closest("tr")!.getAttribute("aria-rowindex")).toBe("302");
      expect(rowIndexes(grid).length).toBeLessThan(40);
    });
  });

  describe("topics open one at a time", () => {
    const named = (name: string, topic: string): IGridVariable => ({
      table: { name: "Shop" },
      name,
      label: `Variable ${name}`,
      keywords: [{ name: topic }],
    });
    const two = [
      named("alpha1", "TopicA"),
      named("alpha2", "TopicA"),
      named("beta1", "TopicB"),
      named("beta2", "TopicB"),
      named("beta3", "TopicB"),
    ];
    const twoCounts: ICountResult = {
      total: counted(100),
      cells: new Map(two.map((v) => [vKey(v.name), row({ E1: counted(9) })])),
    };
    const twoFilters: IGridFilters = {
      ...filters,
      topicTree: [{ name: "TopicA" }, { name: "TopicB" }],
    };
    const mountTwo = (search = "") =>
      mountGrid(
        {
          variables: two,
          counts: twoCounts,
          filters: { ...twoFilters, search },
        },
        new Set(),
        false
      );
    const shown = (grid: Grid) =>
      grid
        .findAll("tbody th[scope=row]")
        .map((h) => rowName(h).match(/^(?:alpha|beta)\d/)?.[0])
        .filter((x) => x !== undefined);
    const column = (grid: Grid) =>
      grid.find('input[aria-label^="Select E1"]').attributes("aria-label");

    it("opens with the first topic open and the others closed", async () => {
      const grid = await mountTwo();
      expect(shown(grid)).toEqual(["alpha1", "alpha2"]);
      expect(
        grid
          .findAll("tbody th[aria-expanded]")
          .map((b) => b.attributes("aria-expanded"))
      ).toEqual(["true", "false"]);
    });

    it("opens the first topic of a new data set, also after the user closed one", async () => {
      const grid = await mountTwo();
      await openTopic(grid, "TopicB");
      await grid.setProps({
        variables: [named("gamma1", "TopicC"), named("delta1", "TopicD")],
        filters: {
          ...twoFilters,
          topicTree: [{ name: "TopicC" }, { name: "TopicD" }],
        },
      });
      expect(
        grid
          .findAll("tbody th[aria-expanded]")
          .map((b) => b.attributes("aria-expanded"))
      ).toEqual(["true", "false"]);
    });

    it("closes the open topic when another opens, and closes it again on a second click", async () => {
      const grid = await mountTwo();
      expect(shown(grid)).toEqual(["alpha1", "alpha2"]);
      await openTopic(grid, "TopicB");
      expect(shown(grid)).toEqual(["beta1", "beta2", "beta3"]);
      await grid
        .findAll("button")
        .find((b) => b.text() === "TopicB")
        ?.trigger("click");
      expect(shown(grid)).toEqual([]);
    });

    it("keeps the chosen topic while searching and opens the first match when the chosen topic has none", async () => {
      const grid = await mountTwo();
      await openTopic(grid, "TopicB");
      await grid.setProps({ filters: { ...twoFilters, search: "alpha" } });
      expect(shown(grid)).toEqual(["alpha1", "alpha2"]);
      await grid.setProps({ filters: { ...twoFilters, search: "a" } });
      expect(shown(grid)).toEqual(["beta1", "beta2", "beta3"]);
    });

    it.each([
      ["the first topic open", undefined, "", "Select E1 (5 cells)"],
      ["TopicB open", "TopicB", "", "Select E1 (5 cells)"],
      ["a search matching both", undefined, "variable", "Select E1 (5 cells)"],
    ])(
      "the column checkbox with %s covers the cells of every topic",
      async (_, open, search, expected) => {
        const grid = await mountTwo(search);
        if (open) await openTopic(grid, open);
        expect(column(grid)).toBe(expected);
      }
    );

    it("keeps Select all on every cell, also in closed topics", async () => {
      const grid = await mountTwo();
      await box(grid, "Select all").setValue(true);
      expect(lastSelection(grid)).toHaveLength(5);
    });
  });

  describe("sticky heading stack", () => {
    const own = (name: string, topic: string): IGridVariable => ({
      table: { name: "Shop" },
      name,
      label: `Variable ${name}`,
      keywords: [{ name: topic }],
    });
    const tree = [
      { name: "Main1" },
      { name: "Sub1a", parent: { name: "Main1" } },
      { name: "Sub1b", parent: { name: "Main1" } },
      { name: "Main2" },
      { name: "Sub2a", parent: { name: "Main2" } },
    ];
    const vars = [
      own("v1", "Sub1a"),
      own("v2", "Sub1a"),
      own("v3", "Sub1b"),
      own("v4", "Sub2a"),
    ];
    const cnt = (list: IGridVariable[]): ICountResult => ({
      total: counted(100),
      cells: new Map(list.map((v) => [vKey(v.name), row({ E1: counted(9) })])),
    });
    const mountFresh = (
      list = vars,
      topicTree = tree,
      extra: Record<string, unknown> = {}
    ) =>
      mountGrid(
        {
          variables: list,
          counts: cnt(list),
          mainTopics: true,
          pageScroll: true,
          topicBar: "stack",
          filters: { ...filters, topicTree },
          ...extra,
        },
        new Set(),
        false
      );
    const mountStack = async (
      list = vars,
      topicTree = tree,
      extra: Record<string, unknown> = {}
    ) => {
      const grid = await mountFresh(list, topicTree, extra);
      if (!extra.filters) {
        await grid
          .findAll("tbody th[aria-expanded] button")
          .find((b) => b.text().startsWith("Main1"))
          ?.trigger("click");
        await openSubtopics(grid);
      }
      return grid;
    };
    const openSubtopics = async (grid: Grid) => {
      const closed = grid
        .findAll("tbody th[aria-expanded=false] button")
        .filter((b) => /^Sub/.test(b.text()));
      for (const button of closed) await button.trigger("click");
    };
    const scrollPageTo = async (top: number, height = 800) => {
      Object.defineProperty(window, "innerHeight", {
        configurable: true,
        value: height,
      });
      vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockReturnValue({
        top: -top,
      } as DOMRect);
      window.dispatchEvent(new Event("scroll"));
      await nextTick();
    };
    const stack = (grid: Grid) =>
      grid.findAll("[data-grid-stack] [data-stack-topic]");
    beforeEach(() => {
      vi.spyOn(window, "scrollTo").mockImplementation(() => {});
    });
    afterEach(() => {
      vi.restoreAllMocks();
      Object.defineProperty(window, "innerHeight", {
        configurable: true,
        value: 768,
      });
    });

    const headingStates = (grid: Grid) =>
      grid
        .findAll("tbody tr:not([data-grid-stack]) th[aria-expanded]")
        .map(
          (h) => `${h.text().split(" ·")[0]}:${h.attributes("aria-expanded")}`
        );
    it.each([
      [
        "opening a main topic shows its subtopics collapsed, no variables",
        ["Main1"],
        ["Main1:true", "Sub1a:false", "Sub1b:false", "Main2:false"],
        [],
      ],
      [
        "opening a subtopic shows its variables and header",
        ["Main1", "Sub1a"],
        ["Main1:true", "Sub1a:true", "Sub1b:false", "Main2:false"],
        ["v1", "v2"],
      ],
      [
        "another main topic closes the first",
        ["Main1", "Sub1a", "Main2"],
        ["Main1:false", "Main2:true", "Sub2a:true"],
        ["v4"],
      ],
      [
        "a main topic with one subtopic opens it too",
        ["Main2"],
        ["Main1:false", "Main2:true", "Sub2a:true"],
        ["v4"],
      ],
    ])("%s", async (_case, clicks, expected, names) => {
      const grid = await mountFresh();
      for (const name of clicks) await clickHeading(grid, name);
      expect(headingStates(grid)).toEqual(expected);
      expect(shownNames(grid)).toEqual(names);
    });

    it("a search expands every topic with a match at every level at once", async () => {
      const grid = await mountFresh(vars, tree, searching);
      expect(shownNames(grid)).toEqual(["v1", "v2", "v3", "v4"]);
    });

    it("starts with every topic collapsed", async () => {
      const grid = await mountFresh();
      expect(
        grid
          .findAll("tbody th[aria-expanded]")
          .map(
            (h) => `${h.text().split(" ·")[0]}:${h.attributes("aria-expanded")}`
          )
      ).toEqual(["Main1:false", "Main2:false"]);
      expect(shownNames(grid)).toEqual([]);
    });

    it("puts the event header right under the heading and above a set row, with none between the set and its variables", async () => {
      const withSet = [
        { ...own("v1", "Sub1a"), variableSet: { name: "SetX" } },
        own("v2", "Sub1a"),
        own("v3", "Sub1b"),
        own("v4", "Sub2a"),
      ];
      const grid = await mountStack(withSet);
      const labels = () =>
        grid
          .findAll("tbody tr:not([data-grid-stack]):not([data-grid-pin])")
          .map((r) => {
            const input = r.find("input[aria-label^='Select all variables']");
            return input.exists()
              ? "header"
              : rowName(r.find("th")).split(" ·")[0]!.replace(/\s+/g, " ");
          });
      expect(labels().slice(0, 4)).toEqual([
        "Main1",
        "Sub1a",
        "header",
        "SetX1 variable",
      ]);
      await clickHeading(grid, "SetX");
      expect(labels().slice(0, 6)).toEqual([
        "Main1",
        "Sub1a",
        "header",
        "SetX1 variable",
        "v1",
        "v2",
      ]);
    });

    describe("sets under a topic", () => {
      const inSet = (name: string, topic: string, set: string) => ({
        ...own(name, topic),
        variableSet: { name: set },
      });
      const setHeads = (grid: Grid) =>
        grid
          .findAll(
            "tbody tr:not([data-grid-stack]):not([data-grid-pin]) th[aria-expanded]"
          )
          .map(
            (h) =>
              `${h
                .text()
                .split(" ·")[0]!
                .replace(/\d+ variables?$/, "")}:${h.attributes(
                "aria-expanded"
              )}`
          );

      it("opening a topic with two sets shows both collapsed next to the loose variables", async () => {
        const list = [
          inSet("v5", "Sub1a", "SetA"),
          inSet("v6", "Sub1a", "SetB"),
          own("v7", "Sub1a"),
          own("v3", "Sub1b"),
        ];
        const grid = await mountFresh(list);
        await clickHeading(grid, "Main1");
        await clickHeading(grid, "Sub1a");
        expect(setHeads(grid)).toEqual([
          "Main1:true",
          "Sub1a:true",
          "SetA:false",
          "SetB:false",
          "Sub1b:false",
        ]);
        expect(shownNames(grid)).toEqual(["v7"]);
        expect(
          grid
            .find('input[aria-label="Select all variables in Sub1a"]')
            .exists()
        ).toBe(true);
      });

      it("a topic with only one set shows it collapsed and no Other variables group", async () => {
        const list = [inSet("v5", "Sub2a", "SetA"), own("v6", "Sub1a")];
        const grid = await mountFresh(list);
        await clickHeading(grid, "Main2");
        expect(setHeads(grid)).toEqual([
          "Main1:false",
          "Main2:true",
          "Sub2a:true",
          "SetA:false",
        ]);
        expect(shownNames(grid)).toEqual([]);
      });

      it("a search opens every set with a match", async () => {
        const list = [
          inSet("v5", "Sub1a", "SetA"),
          inSet("v6", "Sub1a", "SetB"),
        ];
        const grid = await mountFresh(list, tree, {
          filters: { ...filters, search: "Variable", topicTree: tree },
        });
        expect(shownNames(grid)).toEqual(["v5", "v6"]);
        expect(setHeads(grid)).toContain("SetA:true");
        expect(setHeads(grid)).toContain("SetB:true");
      });
    });

    describe("Other variables group under a topic", () => {
      const heads = (grid: Grid) =>
        grid
          .findAll(
            "tbody tr:not([data-grid-stack]):not([data-grid-pin]) th[aria-expanded]"
          )
          .map(
            (h) => `${h.text().split(" ·")[0]}:${h.attributes("aria-expanded")}`
          );
      const list = [own("v5", "Main1"), own("v1", "Sub1a")];

      it("puts the loose variables of a topic with subtopics in a collapsed group after them", async () => {
        const grid = await mountFresh(list);
        await clickHeading(grid, "Main1");
        expect(heads(grid)).toEqual([
          "Main1:true",
          "Sub1a:false",
          "Other variables:false",
        ]);
        expect(shownNames(grid)).toEqual([]);
      });

      it("shows the event header and the variables once the group is opened", async () => {
        const grid = await mountFresh(list);
        await clickHeading(grid, "Main1");
        await clickHeading(grid, "Other variables");
        expect(shownNames(grid)).toEqual(["v5"]);
        expect(
          grid
            .find('input[aria-label="Select all variables in Other variables"]')
            .exists()
        ).toBe(true);
      });

      it("a search shows the group expanded when a loose variable matches", async () => {
        const grid = await mountFresh(list, tree, {
          filters: { ...filters, search: "Variable v5", topicTree: tree },
        });
        expect(shownNames(grid)).toEqual(["v5"]);
        expect(heads(grid)).toContain("Other variables:true");
      });

      it("a topic with only its own variables shows them directly", async () => {
        const grid = await mountFresh([own("v6", "Sub1a")]);
        await clickHeading(grid, "Main1");
        expect(heads(grid)).not.toContain("Other variables:false");
        expect(shownNames(grid)).toEqual(["v6"]);
      });
    });

    describe("variable rows and headings", () => {
      const setRows = [
        { ...own("v5", "Sub1a"), variableSet: { name: "SetA" } },
        { ...own("v6", "Sub1a"), variableSet: { name: "SetA" } },
        own("v1", "Sub1b"),
      ];
      const openSet = async () => {
        const grid = await mountFresh(setRows);
        await clickHeading(grid, "Main1");
        await clickHeading(grid, "Sub1a");
        await clickHeading(grid, "SetA");
        return grid;
      };
      const firstRow = (grid: Grid) =>
        grid
          .findAll("tbody tr:not([data-grid-stack]):not([data-grid-pin])")
          .find((r) => r.find("th").text().startsWith("Variable v5"))!;

      it("shows the label first, clamped to two lines, and the name second as an identifier", async () => {
        const row = firstRow(await openSet());
        const label = row.find("span.line-clamp-2");
        expect(label.text()).toBe("Variable v5");
        const name = row.find("span.font-mono");
        expect(name.text()).toBe("v5");
        expect(label.element.compareDocumentPosition(name.element)).toBe(
          Node.DOCUMENT_POSITION_FOLLOWING
        );
      });

      it("names the row checkbox 'label (name)'", async () => {
        const row = firstRow(await openSet());
        expect(row.find("input").attributes("aria-label")).toBe(
          "Select Variable v5 (v5)"
        );
      });

      it("has a details button per row that emits the variable on tap", async () => {
        const grid = await openSet();
        const button = firstRow(grid).find(
          'button[aria-label="Details of Variable v5"]'
        );
        expect(button.classes()).toEqual(
          expect.arrayContaining(["h-6", "w-6"])
        );
        await button.trigger("click");
        expect(grid.emitted("variableClick")).toEqual([[setRows[0]]]);
      });

      it.each([
        ["a subtopic", "Sub1b"],
        ["a main topic", "Main1"],
      ])("counts the variables in %s heading", async (_case, name) => {
        const grid = await openSet();
        const head = grid
          .findAll("tbody th[aria-expanded]")
          .find((h) => h.text().startsWith(name))!;
        expect(head.text()).toMatch(/· \d+ variables?/);
      });

      it("counts the variables of a set on its own second line, not in a heading", async () => {
        const grid = await openSet();
        const head = grid
          .findAll("tbody th[aria-expanded]")
          .find((h) => h.text().startsWith("SetA"))!;
        expect(head.text()).toBe("SetA2 variables");
      });

      it("labels the block header checkbox 'Select all variables' with a specific accessible name", async () => {
        const grid = await openSet();
        const box = grid.find(
          'input[aria-label="Select all variables in Sub1a"]'
        );
        expect(box.exists()).toBe(true);
        expect(box.element.closest("th")!.textContent!.trim()).toBe(
          "Select all"
        );
      });

      it("labels both axes in the corner cell and fixes the name column width", async () => {
        const grid = await openSet();
        const corner = grid.find("thead th");
        expect(corner.text()).toContain("Variables");
        expect(corner.text()).toContain("Collection events");
        expect(corner.find("[aria-hidden=true]").exists()).toBe(true);
        expect(corner.classes()).toEqual(
          expect.arrayContaining(["min-w-56", "lg:min-w-64"])
        );
        expect(firstRow(grid).find("th").classes()).toEqual(
          expect.arrayContaining(["min-w-56", "lg:min-w-64"])
        );
      });
    });

    describe("sideways scroll inside the grid area", () => {
      const sized = () => {
        vi.spyOn(HTMLElement.prototype, "offsetWidth", "get").mockReturnValue(
          2000
        );
        Object.defineProperty(HTMLElement.prototype, "clientWidth", {
          configurable: true,
          get: () => 800,
        });
      };
      afterEach(() => {
        Reflect.deleteProperty(HTMLElement.prototype, "clientWidth");
      });
      const shift = (grid: Grid) =>
        (grid.find("div.border").element as HTMLElement).style.getPropertyValue(
          "--grid-shift"
        );
      const wheel = async (grid: Grid, init: WheelEventInit) => {
        const event = new WheelEvent("wheel", { cancelable: true, ...init });
        Object.defineProperty(event, "shiftKey", {
          value: init.shiftKey ?? false,
        });
        grid.find("div.border").element.dispatchEvent(event);
        await nextTick();
        return event;
      };

      it.each([
        ["a sideways swipe", { deltaX: 100, deltaY: 0 }, "100px"],
        ["shift and the wheel", { deltaY: 150, shiftKey: true }, "150px"],
        ["a swipe past the end stops at the end", { deltaX: 5000 }, "1200px"],
      ])("moves the grid on %s", async (_case, init, expected) => {
        sized();
        const grid = await mountStack();
        const event = await wheel(grid, init);
        expect(shift(grid)).toBe(expected);
        expect(event.defaultPrevented).toBe(true);
      });

      it("leaves a vertical wheel to the page", async () => {
        sized();
        const grid = await mountStack();
        const event = await wheel(grid, { deltaY: 120 });
        expect(shift(grid)).toBe("0px");
        expect(event.defaultPrevented).toBe(false);
      });

      it("follows the scrollbar pinned under the grid", async () => {
        sized();
        const grid = await mountStack();
        const bar = grid.find("[data-grid-scrollbar]");
        Object.defineProperty(bar.element, "scrollLeft", {
          configurable: true,
          writable: true,
          value: 300,
        });
        await bar.trigger("scroll");
        expect(shift(grid)).toBe("300px");
      });

      it("has no scrollbar when the grid fits", async () => {
        const grid = await mountStack();
        expect(grid.find("[data-grid-scrollbar]").isVisible()).toBe(false);
      });
    });

    it("has no band and no previous or next buttons", async () => {
      const grid = await mountStack();
      expect(grid.find("[data-grid-band]").exists()).toBe(false);
    });

    it.each([
      ["at the top", 0, ["Main1", "Sub1a"]],
      ["when the next subtopic sticks", 192, ["Main1", "Sub1b"]],
      ["when the next main topic sticks", 384, ["Main2"]],
    ])("stacks the headings of the top row %s", async (_c, top, expected) => {
      const grid = await mountStack();
      await scrollPageTo(top);
      expect(stack(grid).map((r) => r.attributes("data-stack-topic"))).toEqual(
        expected
      );
    });

    it("indents only headings, never variables", async () => {
      const grid = await mountStack();
      const paddings = grid
        .findAll("tbody th[scope=row]")
        .filter((h) => /^v\d/.test(rowName(h)))
        .map((h) => h.find("span").attributes("style"));
      expect(paddings.length).toBeGreaterThan(0);
      expect(new Set(paddings)).toEqual(new Set(["padding-left: 0rem;"]));
    });

    const clickHeading = async (grid: Grid, name: string) => {
      await grid
        .findAll("tbody th[aria-expanded] button")
        .find((b) => b.text() === name)
        ?.trigger("click");
    };
    const shownNames = (grid: Grid) =>
      grid
        .findAll("tbody th[scope=row]")
        .map((h) => rowName(h).match(/^v\d/)?.[0])
        .filter((x) => x !== undefined);
    it("collapses and expands a subtopic freely and keeps the other open", async () => {
      const grid = await mountStack();
      await clickHeading(grid, "Sub1a");
      expect(shownNames(grid)).toEqual(["v3"]);
      await clickHeading(grid, "Sub1a");
      expect(shownNames(grid)).toEqual(["v1", "v2", "v3"]);
    });

    it("closes an open main topic and opens another by closing the first", async () => {
      const grid = await mountStack();
      await clickHeading(grid, "Main1");
      expect(shownNames(grid)).toEqual([]);
      await clickHeading(grid, "Main2");
      expect(shownNames(grid)).toEqual(["v4"]);
      await clickHeading(grid, "Main1");
      expect(shownNames(grid)).toEqual([]);
    });

    describe("header counts, manager checkboxes and fixed columns", () => {
      const withEvents = (list: IGridVariable[]) => ({
        ...cnt(list),
        events: new Map([
          ["E1", counted(900)],
          ["E2", { kind: "belowThreshold" as const }],
        ]),
      });
      const mountWith = (extra: Record<string, unknown> = {}) =>
        mountFresh(vars, tree, { counts: withEvents(vars), ...extra });
      const headerNumbers = (grid: Grid) =>
        grid
          .findAll(
            "thead th[role=columnheader] span[title] > [aria-hidden=true]"
          )
          .map((h) => h.text());

      it("names each header count as participants in the event", async () => {
        const grid = await mountWith({ threshold: 15 });
        expect(
          grid.findAll("thead span[title]").map((e) => e.attributes("title"))
        ).toEqual([
          "900 participants in E1",
          "fewer than 15 participants in E2",
        ]);
      });

      it("shows the participants of each event and keeps them when topics close", async () => {
        const grid = await mountWith({ threshold: 15 });
        expect(headerNumbers(grid)).toEqual(["900", "<15"]);
        await clickHeading(grid, "Main1");
        expect(headerNumbers(grid)).toEqual(["900", "<15"]);
      });

      it.each([
        ["without the manager switch", false, 0],
        ["with the manager switch", true, 3],
      ])("renders the header checkboxes %s", async (_case, manager, count) => {
        const grid = await mountWith({ manager });
        expect(grid.findAll("thead input[type=checkbox]")).toHaveLength(count);
      });

      it("reserves the header checkbox space for everyone so widths do not change", async () => {
        const plain = await mountWith({ manager: false });
        const manager = await mountWith({ manager: true });
        const reserved = (g: Grid) =>
          g.findAll("thead th[role=columnheader] [aria-hidden=true].h-5")
            .length;
        expect(reserved(plain)).toBe(3);
        expect(reserved(manager)).toBe(0);
      });

      it("selects the cells of a column across all topics from the manager checkbox", async () => {
        const grid = await mountWith({ manager: true });
        await grid.find('thead input[aria-label^="Select E1"]').setValue(true);
        expect(lastSelection(grid)).toHaveLength(
          vars.filter((v) => cnt(vars).cells.get(vKey(v.name))?.has("E1"))
            .length
        );
      });

      it("aligns the checkboxes to the left of their column in header cells and the event header", async () => {
        const grid = await mountWith({ manager: true });
        await clickHeading(grid, "Main1");
        await clickHeading(grid, "Sub1a");
        const wrappers = grid
          .findAll('thead th[role=columnheader]:not([data-col="0"]) > span')
          .map((w) => w.classes());
        expect(wrappers.length).toBeGreaterThan(0);
        for (const classes of wrappers)
          expect(classes).toContain("items-start");
        const eventHeaderCells = grid.findAll("tbody th[scope=col] > span");
        expect(eventHeaderCells.length).toBeGreaterThan(0);
        for (const cell of eventHeaderCells) {
          expect(cell.classes()).toContain("items-start");
        }
      });

      describe("hint while every topic is collapsed", () => {
        const HINT = "Open a topic to see its variables";
        const count = (grid: Grid) => grid.text().split(HINT).length - 1;

        it("shows once at the start and goes away when a topic opens", async () => {
          const grid = await mountWith();
          expect(count(grid)).toBe(1);
          await clickHeading(grid, "Main1");
          expect(count(grid)).toBe(0);
        });

        it("is back when the last open topic closes", async () => {
          const grid = await mountWith();
          await clickHeading(grid, "Main1");
          await clickHeading(grid, "Main1");
          expect(count(grid)).toBe(1);
        });

        it("is not shown while searching", async () => {
          const grid = await mountWith({
            filters: { ...filters, search: "Variable", topicTree: tree },
          });
          expect(count(grid)).toBe(0);
        });
      });

      it("labels the corner with the participants axis and the variable count in view", async () => {
        const grid = await mountWith();
        const corner = grid.find("thead th").text().replace(/\s+/g, " ");
        expect(corner).toMatch(
          /Collection events →\s?\d[\d,]* participants Variables/
        );
        expect(corner).toMatch(/Variables \(\d+\) ↓/);
      });

      it("ends every row with an empty filler cell that takes the remaining width", async () => {
        const grid = await mountWith();
        await clickHeading(grid, "Main1");
        await clickHeading(grid, "Sub1a");
        const rows = grid
          .findAll("tbody tr[role=row]")
          .filter((r) => r.findAll("th,td").length > 1);
        expect(rows.length).toBeGreaterThan(0);
        for (const r of [grid.find("thead tr"), ...rows]) {
          const last = r.findAll("th,td").at(-1)!;
          expect(last.attributes("aria-hidden")).toBe("true");
          expect(last.text()).toBe("");
        }
      });

      it("gives every event column the same fixed width", async () => {
        const grid = await mountWith();
        const cols = grid
          .findAll("colgroup col")
          .map((c) => c.attributes("style"));
        expect(cols.length).toBe(4);
        expect(new Set(cols.slice(1, -1)).size).toBe(1);
        expect(cols.at(-1)).toBeUndefined();
        expect(grid.find("table").classes()).toContain("table-fixed");
      });
    });

    const searching = {
      filters: { ...filters, search: "Variable", topicTree: tree },
    };

    it("shows every topic with a match expanded while searching, and lets the user collapse one", async () => {
      const grid = await mountStack(vars, tree, searching);
      expect(shownNames(grid)).toEqual(["v1", "v2", "v3", "v4"]);
      await clickHeading(grid, "Sub1a");
      expect(shownNames(grid)).toEqual(["v3", "v4"]);
      await clickHeading(grid, "Main2");
      expect(shownNames(grid)).toEqual(["v3"]);
      await clickHeading(grid, "Main2");
      expect(shownNames(grid)).toEqual(["v3", "v4"]);
    });

    it("hides topics without a match while searching", async () => {
      const grid = await mountStack(vars, tree, {
        filters: { ...filters, search: "Variable v4", topicTree: tree },
      });
      expect(
        grid
          .findAll("tbody th[aria-expanded]")
          .map((h) => h.text().split(" ·")[0])
      ).toEqual(["Main2", "Sub2a"]);
    });

    it("returns to the earlier browse state when the search is cleared", async () => {
      const grid = await mountStack();
      await clickHeading(grid, "Sub1a");
      await grid.setProps({ filters: { ...searching.filters } });
      expect(shownNames(grid)).toEqual(["v1", "v2", "v3", "v4"]);
      await grid.setProps({ filters: { ...filters, topicTree: tree } });
      expect(shownNames(grid)).toEqual(["v3"]);
    });

    it("has no checkboxes in the global header and keeps the event names", async () => {
      const grid = await mountStack();
      const head = grid.find("thead");
      expect(head.find("input").exists()).toBe(false);
      expect(head.text()).toContain("E1");
    });

    it("lists variables without a topic in an Other variables group at the end", async () => {
      const grid = await mountStack([...vars, own("v5", "Nowhere")]);
      await clickHeading(grid, "Other variables");
      expect(shownNames(grid)).toEqual(["v5"]);
      await grid
        .find('input[aria-label="Select all variables in Other variables"]')
        .setValue(true);
      const selected = grid
        .emitted("update:modelValue")!
        .at(-1)![0] as Set<string>;
      expect([...selected].map((k) => JSON.parse(k).variable.name)).toEqual([
        "v5",
      ]);
    });

    it("toggles a stacked heading when its title is clicked, not only the chevron", async () => {
      const grid = await mountStack();
      await scrollPageTo(240);
      const toggler = grid.find(
        "[data-stack-topic='Sub1b'] button[aria-label='Collapse Sub1b']"
      );
      await toggler.find("span").trigger("click");
      expect(toggler.attributes("aria-expanded")).toBe("false");
    });

    it("scrolls a collapsed stuck heading to its stuck place, and leaves a visible one alone", async () => {
      const grid = await mountStack();
      await scrollPageTo(240);
      const scrollTo = vi.mocked(window.scrollTo);
      scrollTo.mockClear();
      await grid
        .find("[data-stack-topic='Sub1b'] button[aria-label='Collapse Sub1b']")
        .trigger("click");
      await flushPromises();
      expect(scrollTo).toHaveBeenCalledTimes(1);
      scrollTo.mockClear();
      await scrollPageTo(0);
      await clickHeading(grid, "Sub1a");
      await flushPromises();
      expect(scrollTo).not.toHaveBeenCalled();
    });

    describe("event header per topic", () => {
      const headerRowOf = (grid: Grid, topic: string) =>
        grid
          .findAll("tbody tr")
          .find((r) =>
            r
              .find(`input[aria-label="Select all variables in ${topic}"]`)
              .exists()
          );

      it("sits right above the variables of a topic, not under a heading with only subtopics, and replaces the checkbox after the name", async () => {
        const grid = await mountStack();
        expect(
          grid
            .findAll("tbody th[aria-expanded]")
            .some((h) => h.find("input").exists())
        ).toBe(false);
        expect(headerRowOf(grid, "Main1")).toBeUndefined();
        const sub = headerRowOf(grid, "Sub1a")!;
        expect(sub.find("input").attributes("aria-label")).toBe(
          "Select all variables in Sub1a"
        );
        expect(sub.findAll("th[scope=col]").length).toBeGreaterThan(0);
        const rows = grid.findAll("tbody tr").map((r) => r.element);
        expect(rows[rows.indexOf(sub.element) + 1]!.textContent).toContain(
          "v1"
        );
      });

      it("selects the cells of one event inside this topic only", async () => {
        const grid = await mountStack();
        await headerRowOf(grid, "Sub1a")!
          .find('input[aria-label="Select E1 in Sub1a"]')
          .setValue(true);
        const selected = grid
          .emitted("update:modelValue")!
          .at(-1)![0] as Set<string>;
        expect(
          [...selected].map((k) => JSON.parse(k).variable.name).sort()
        ).toEqual(["v1", "v2"]);
      });
    });

    it("flips the chevron and marks the heading busy before the work runs", async () => {
      const grid = await mountStack();
      heldFrames();
      const heading = () =>
        grid
          .findAll("tbody th[aria-expanded]")
          .find((h) => h.text().startsWith("Sub1a"))!;
      await heading().find("button").trigger("click");
      expect(heading().attributes("aria-expanded")).toBe("false");
      expect(heading().attributes("aria-busy")).toBe("true");
      expect(shownNames(grid)).toEqual(["v1", "v2", "v3"]);
      runFrames();
      await flushPromises();
      expect(heading().attributes("aria-busy")).toBeUndefined();
      expect(shownNames(grid)).toEqual(["v3"]);
    });

    it("opens the first topic with a match when a search leaves the open one empty", async () => {
      const grid = await mountStack();
      await clickHeading(grid, "Main2");
      await grid.setProps({
        filters: { ...filters, search: "Variable v1", topicTree: tree },
      });
      expect(shownNames(grid)).toEqual(["v1"]);
    });

    it("shows how many variables each heading holds in the current view", async () => {
      const grid = await mountStack(vars, tree, searching);
      expect(
        grid.findAll("tbody th[aria-expanded]").map((h) => h.text())
      ).toEqual([
        expect.stringContaining("Main1 · 3 variables"),
        expect.stringContaining("Sub1a · 2 variables"),
        expect.stringContaining("Sub1b · 1 variable"),
        expect.stringContaining("Main2 · 1 variable"),
        expect.stringContaining("Sub2a · 1 variable"),
      ]);
    });

    it("lets a stuck heading collapse through its chevron", async () => {
      const grid = await mountStack();
      await grid
        .findAll("[data-grid-stack] [data-stack-topic='Sub1a'] button")
        .find((b) => b.attributes("aria-label") === "Collapse Sub1a")!
        .trigger("click");
      expect(shownNames(grid)).toEqual(["v3"]);
    });

    it("opens the pinned next heading when it is clicked", async () => {
      const grid = await mountStack();
      await clickHeading(grid, "Sub1a");
      await flushPromises();
      await scrollPageTo(0, 100);
      const pin = grid.find("[data-grid-pin]");
      expect(pin.text()).toContain("Sub1b");
      await pin.find("button").trigger("click");
      await flushPromises();
      expect(shownNames(grid)).toEqual(["v3"]);
    });

    it("pins the next heading at the bottom of the screen and keeps it when its real place is in view", async () => {
      const grid = await mountStack();
      await scrollPageTo(0, 200);
      const pin = grid.find("[data-grid-pin]");
      expect(pin.text()).toContain("Sub1b");
      await pin.find("button").trigger("click");
      await flushPromises();
      expect(window.scrollTo).toHaveBeenCalled();
      await scrollPageTo(0, 800);
      await flushPromises();
      const settled = grid.find("[data-grid-pin]");
      expect(settled.exists()).toBe(true);
      expect(settled.attributes("data-pin-floating")).toBe("false");
      expect(settled.find("button").exists()).toBe(false);
    });

    it("closes the open sibling when the pinned heading opens its sibling", async () => {
      const grid = await mountStack();
      expect(shownNames(grid)).toEqual(["v1", "v2", "v3"]);
      await scrollPageTo(0, 200);
      await grid.find("[data-grid-pin] button").trigger("click");
      await flushPromises();
      expect(shownNames(grid)).toEqual(["v3"]);
    });
  });
});
