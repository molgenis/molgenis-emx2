import {
  enableAutoUnmount,
  flushPromises,
  mount,
  type DOMWrapper,
} from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { computed, defineComponent, nextTick, ref } from "vue";
import Table from "../../../../app/components/variableGrid/Table.vue";
import { cellKey, variableKey } from "../../../../app/utils/variableGrid/rows";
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
  return identifier.exists()
    ? identifier.text()
    : h.text().replace(/Details of .*$/, "");
};
const variable = (name: string, parent?: string): IGridVariable => ({
  table: { name: "Shop" },
  name,
  keywords: [{ name: "Health" }],
  ...(parent ? { parentVariable: { name: parent } } : {}),
});
const variables = [
  variable("v1", "Parent P"),
  variable("v2", "Parent P"),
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
      manager: true,
      ...props,
    },
  });
  if (open) {
    await openTopic(grid, open);
    for (const expander of grid.findAll(
      'tbody button[aria-expanded=false][aria-label*=" of "]'
    )) {
      await expander.trigger("click");
    }
  }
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
  grid
    .findAll("th")
    .find(
      (h) =>
        h.text().startsWith(text) &&
        !h.element.closest("[data-grid-stack],[data-grid-pin]")
    )!;
const detailsButton = (cells: DOMWrapper<Element>, name: string) =>
  cells.findAll("button").find((b) => b.text() === `Details of ${name}`);
const trCells = (grid: Grid, index: number) =>
  grid.findAll("tr")[index]!.findAll("th,td");
const rowCells = (grid: Grid, index: number) =>
  grid
    .findAll("tr")
    [index === 0 ? 0 : index === 1 ? 2 : index + 2]!.findAll("th,td");

const statusText = (grid: { find: (s: string) => { text: () => string } }) =>
  grid.find('[role="status"]').text().replace(/\s+/g, " ");
const NO_COUNT = /\s*· \d+ variables?/;
describe("variable grid table", () => {
  it("shows an info button that opens the documentation of a topic with a link, in a new tab", async () => {
    const grid = await mountGrid(
      {
        filters: {
          ...filters,
          topicTree: [
            { name: "Health", ontologyTermURI: "https://example.org/health" },
          ],
        },
      },
      new Set(),
      false
    );
    const link = grid.find('a[href="https://example.org/health"]');
    expect(link.attributes("target")).toBe("_blank");
    expect(link.attributes("rel")).toContain("noopener");
    expect(link.text()).toContain("More about Health (opens in a new tab)");
  });

  it("toggles a column from a click anywhere in its header cell, once", async () => {
    const grid = await mountGrid();
    const head = headerWith(grid, "E1");
    await head.find("span.whitespace-nowrap").trigger("click");
    expect(lastSelection(grid)).toEqual([
      key("v1", "E1"),
      key("v2", "E1"),
      key("v3", "E1"),
    ]);
    expect(grid.emitted("update:modelValue")).toHaveLength(1);
  });

  it("shows no info button for a topic without a link", async () => {
    const grid = await mountGrid({}, new Set(), false);
    expect(grid.find('a[target="_blank"]').exists()).toBe(false);
  });

  it("shows the total, the variable count and a count per cell", async () => {
    const grid = await mountGrid();
    expect(grid.text()).toContain("3 variables found");
    expect(grid.text()).toContain("100");
    expect(rowCells(grid, 3).map((c) => c.text())).toEqual([
      "v1Details of v1",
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

  it("reports zero variables in the status line and keeps the grid when no variable matches", async () => {
    const grid = await mountGrid({ filters: { ...filters, search: "zzzzz" } });
    expect(statusText(grid)).toContain("0 variables found");
    expect(grid.find("table").exists()).toBe(true);
  });

  it("names each active filter in the status line, undoes it, and brings the rows back", async () => {
    const Harness = defineComponent({
      components: { Table },
      setup() {
        const selectedOnly = ref<ReadonlySet<string> | undefined>(new Set());
        const search = ref("zzzzz");
        return {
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
      template: `<Table v-model="selection" :variables="variables" :counts="counts" :filters="pageFilters"
          @showAll="selectedOnly = undefined" @clearSearch="search = ''" />`,
    });
    const page = mount(Harness, { attachTo: document.body });
    await nextTick();
    expect(statusText(page)).toContain("0 variables found");
    expect(statusText(page)).toContain("Selected only (show all)");
    expect(statusText(page)).toContain('Search "zzzzz" (clear)');
    const link = (text: string) =>
      page.findAll("button").find((b) => b.text() === text)!;
    await link("(clear)").trigger("click");
    await link("(show all)").trigger("click");
    expect(statusText(page)).toContain("3 variables found");
    expect(statusText(page)).not.toContain("Selected only");
    expect(page.text()).toContain("Health");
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

  it("shows the found and participants line below the grid, with the status slot", async () => {
    const grid = await mountGrid({}, new Set(), false);
    expect(statusText(grid)).toContain("3 variables found");
    expect(statusText(grid)).toContain("Participants: 100");
    const root = grid.element;
    expect(root.lastElementChild!.getAttribute("role")).toBe("status");
  });

  it("explains the small numbers when the threshold is known", async () => {
    const grid = await mountGrid({ threshold: 15 });
    expect(statusText(grid)).toContain("<15 fewer than 15 participants");
    expect(statusText(grid)).toContain("0 no data");
    expect(statusText(grid)).toContain("Click a number to add it to the cart");
  });

  describe("variables without data and the heading slot", () => {
    const readStatus = async (hideWithoutData: boolean) => {
      const grid = mount(Table, {
        attachTo: document.body,
        props: {
          variables: [...variables, variable("v4")],
          filters: { ...filters, hideWithoutData },
          counts,
          modelValue: new Set<string>(),
        },
      });
      await nextTick();
      const link = grid
        .findAll("button")
        .find((b) => /show|hide/.test(b.text()));
      await link!.trigger("click");
      return [statusText(grid), grid.emitted("toggleHidden")];
    };

    it.each([
      [true, "1 without data hidden (show)"],
      [false, "1 without data shown (hide)"],
    ])(
      "offers the switch when hideWithoutData is %s",
      async (hide, expected) => {
        const [text, emitted] = await readStatus(hide);
        expect(text).toContain(expected);
        expect(emitted).toHaveLength(1);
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
        },
        slots: { headingEnd: "<span data-end>selected only</span>" },
      });
      expect(grid.findAll("[data-end]")).toHaveLength(1);
      expect(
        grid.find("[data-end]").element.closest("[data-stack-topic]")
      ).not.toBeNull();
    });
  });

  describe("a parent variable as a parent variable row", () => {
    const parentRows = (grid: Grid) => rowCells(grid, 2);
    const parentCell = (grid: Grid, col: number) => parentRows(grid)[col]!;

    it("is a row with a chevron, its name, its subvariable count and a details button", async () => {
      const grid = await mountGrid();
      const [name] = parentRows(grid);
      expect(name!.text()).toContain("Parent P");
      expect(
        name!
          .find('button[aria-label="Hide 2 subvariables of Parent P"]')
          .exists()
      ).toBe(true);
      expect(name!.find('button[aria-expanded="true"]').exists()).toBe(true);
      expect(detailsButton(name!, "Parent P")).toBeDefined();
    });

    it("shows per event the highest count of its variables, never below one of them", async () => {
      const grid = await mountGrid();
      expect(parentCell(grid, 1).text()).toBe("Parent P at E120");
      expect(parentCell(grid, 2).text()).toBe("Parent P at E2<threshold");
    });

    it("leaves a cell empty when none of its variables has data", async () => {
      const grid = await mountGrid({
        filters: { ...filters, collectionEvents: ["E1", "E3"] },
      });
      expect(parentCell(grid, 2).attributes("aria-selected")).toBeUndefined();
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
      expect(parentCell(grid, 1).attributes("aria-selected")).toBe(expected);
    });

    it("selects its variables that have data in that event when the cell is clicked", async () => {
      const grid = await mountGrid();
      await parentCell(grid, 1).trigger("click");
      expect(lastSelection(grid)).toEqual(
        [key("v1", "E1"), key("v2", "E1")].sort()
      );
    });

    it("lists its variables as normal rows under it, and hides them on collapse while keeping the selection", async () => {
      const grid = await mountGrid({}, new Set([key("v1", "E1")]));
      expect(rowName(rowCells(grid, 3)[0]!)).toBe("v1");
      await parentRows(grid)[0]!.find("button[aria-expanded]").trigger("click");
      expect(grid.text()).not.toContain("v1");
      expect(parentCell(grid, 1).attributes("aria-selected")).toBe("mixed");
    });

    it("opens its details with Shift+Enter on the row heading", async () => {
      const grid = await mountGrid();
      await parentCell(grid, 0).trigger("keydown", {
        key: "Enter",
        shiftKey: true,
      });
      expect(grid.emitted("parentClick")).toEqual([["Parent P"]]);
      expect(parentCell(grid, 0).attributes("aria-expanded")).toBe("true");
    });

    it("asks for its details through an event", async () => {
      const grid = await mountGrid();
      await detailsButton(parentRows(grid)[0]!, "Parent P")!.trigger("click");
      expect(grid.emitted("parentClick")).toEqual([["Parent P"]]);
    });
  });

  it.each([
    ["Select all", everyCell],
    [
      "Select Parent P and its subvariables",
      [key("v1", "E1"), key("v1", "E2"), key("v2", "E1")],
    ],
    ["Select E1", [key("v1", "E1"), key("v2", "E1"), key("v3", "E1")]],
  ])(
    "keeps the rows of a collapsed parent variable in the checkbox %s",
    async (label, expected) => {
      const grid = await mountGrid();
      const expander = grid.find('button[aria-expanded][aria-label*=" of "]');
      await expander.trigger("click");
      expect(expander.attributes("aria-expanded")).toBe("false");
      expect(headerWith(grid, "Parent P").attributes("aria-expanded")).toBe(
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
        .filter(
          (e) =>
            e.attributes("tabindex") !== "-1" &&
            !e.element.closest("[data-grid-stack],[data-grid-pin]")
        )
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
    await headerWith(grid, "Parent P").find("button").trigger("click");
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
      "Parent P",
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
      "Parent P",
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
      "Arrow keys move, Space selects, Enter opens or expands, Shift and Enter show the details of a parent variable."
    );
  });

  it("shows the threshold in below-threshold cells and in the total", async () => {
    const grid = await mountGrid({ threshold: 15 });
    expect(rowCells(grid, 3)[2]!.text()).toContain("<15");
    expect(rowCells(grid, 3)[2]!.text()).toContain("fewer than 15");
  });

  it("declares a multiselectable grid and numbers its rows", async () => {
    const grid = await mountGrid();
    const table = grid.find("table");
    expect(table.attributes("aria-multiselectable")).toBe("true");
    expect(table.attributes("aria-rowcount")).toBe("7");
    expect(
      grid
        .findAll("tr[aria-rowindex]")
        .map((r) => r.attributes("aria-rowindex"))
    ).toEqual(["1", "2", "3", "4", "5", "6", "7"]);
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
          manager: false,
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
          (h) =>
            `${h.text().split(" ·")[0]!.trim()}:${h.attributes(
              "aria-expanded"
            )}`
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
            (h) =>
              `${h.text().split(" ·")[0]!.trim()}:${h.attributes(
                "aria-expanded"
              )}`
          )
      ).toEqual(["Main1:false", "Main2:false"]);
      expect(shownNames(grid)).toEqual([]);
    });

    it("puts the event header right under the heading and above a parent row, with none between the parent and its variables", async () => {
      const withSet = [
        { ...own("v1", "Sub1a"), parentVariable: { name: "ParentX" } },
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
              : rowName(r.find("th"))
                  .split(" ·")[0]!
                  .replace(/\s+/g, " ")
                  .trim();
          });
      expect(labels().slice(0, 4)).toEqual([
        "Main1",
        "Sub1a",
        "header",
        "ParentX",
      ]);
      await clickHeading(grid, "ParentX");
      expect(labels().slice(0, 6)).toEqual([
        "Main1",
        "Sub1a",
        "header",
        "ParentX",
        "v1",
        "v2",
      ]);
    });

    describe("parent variables under a topic", () => {
      const inParent = (name: string, topic: string, parent: string) => ({
        ...own(name, topic),
        parentVariable: { name: parent },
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
                .replace(/Details of .*$/, "")
                .split(" ·")[0]!
                .replace(/\d+ subvariables?.*$/, "")
                .trim()}:${h.attributes("aria-expanded")}`
          );

      it("opening a topic with two parents shows both collapsed next to the loose variables", async () => {
        const list = [
          inParent("v5", "Sub1a", "ParentA"),
          inParent("v6", "Sub1a", "SetB"),
          own("v7", "Sub1a"),
          own("v3", "Sub1b"),
        ];
        const grid = await mountFresh(list);
        await clickHeading(grid, "Main1");
        await clickHeading(grid, "Sub1a");
        expect(setHeads(grid)).toEqual([
          "Main1:true",
          "Sub1a:true",
          "ParentA:false",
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

      it("a topic with only one parent shows it collapsed and no Other variables group", async () => {
        const list = [inParent("v5", "Sub2a", "ParentA"), own("v6", "Sub1a")];
        const grid = await mountFresh(list);
        await clickHeading(grid, "Main2");
        expect(setHeads(grid)).toEqual([
          "Main1:false",
          "Main2:true",
          "Sub2a:true",
          "ParentA:false",
        ]);
        expect(shownNames(grid)).toEqual([]);
      });

      it("a search opens every parent with a match", async () => {
        const list = [
          inParent("v5", "Sub1a", "ParentA"),
          inParent("v6", "Sub1a", "SetB"),
        ];
        const grid = await mountFresh(list, tree, {
          filters: { ...filters, search: "Variable", topicTree: tree },
        });
        expect(shownNames(grid)).toEqual(["v5", "v6"]);
        expect(setHeads(grid)).toContain("ParentA:true");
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
            (h) =>
              `${h.text().split(" ·")[0]!.trim()}:${h.attributes(
                "aria-expanded"
              )}`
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
      const parentRows = [
        { ...own("v5", "Sub1a"), parentVariable: { name: "ParentA" } },
        { ...own("v6", "Sub1a"), parentVariable: { name: "ParentA" } },
        own("v1", "Sub1b"),
      ];
      const openParent = async () => {
        const grid = await mountFresh(parentRows);
        await clickHeading(grid, "Main1");
        await clickHeading(grid, "Sub1a");
        await clickHeading(grid, "ParentA");
        return grid;
      };
      const firstRow = (grid: Grid) =>
        grid
          .findAll("tbody tr:not([data-grid-stack]):not([data-grid-pin])")
          .find((r) => r.find("th").text().startsWith("Variable v5"))!;

      it("shows the label first on one line, full label on hover, and the name second as an identifier", async () => {
        const row = firstRow(await openParent());
        const label = row.find("span.truncate");
        expect(label.text()).toBe("Variable v5");
        expect(label.attributes("title")).toBe("Variable v5");
        const name = row.find("span.font-mono");
        expect(name.text()).toBe("v5");
        expect(label.element.compareDocumentPosition(name.element)).toBe(
          Node.DOCUMENT_POSITION_FOLLOWING
        );
      });

      it("names the row checkbox 'label (name)'", async () => {
        const row = firstRow(await openParent());
        expect(row.find("input").attributes("aria-label")).toBe(
          "Select Variable v5 (v5)"
        );
      });

      it("has a details button per row that emits the variable on tap", async () => {
        const grid = await openParent();
        const button = detailsButton(firstRow(grid), "Variable v5")!;
        await button.trigger("click");
        expect(grid.emitted("variableClick")).toEqual([[parentRows[0]]]);
      });

      it.each([
        ["a subtopic", "Sub1b"],
        ["a main topic", "Main1"],
      ])("counts the variables in %s heading", async (_case, name) => {
        const grid = await openParent();
        const head = grid
          .findAll("tbody th[aria-expanded]")
          .find((h) => h.text().startsWith(name))!;
        expect(head.text()).toMatch(/· \d+ variables?/);
      });

      it("counts the subvariables of a parent in a toggle next to the details button, not in a heading", async () => {
        const grid = await openParent();
        const head = grid
          .findAll("tbody th[aria-expanded]")
          .find((h) => h.text().startsWith("ParentA"))!;
        expect(head.text().replace(/\s+/g, " ")).toBe(
          "ParentADetails of ParentA 2"
        );
        expect(
          head
            .find('button[aria-label="Hide 2 subvariables of ParentA"]')
            .attributes("title")
        ).toBe("2 subvariables");
      });

      it("labels the block header checkbox 'Select all variables' with a specific accessible name", async () => {
        const grid = await openParent();
        const box = grid.find(
          'input[aria-label="Select all variables in Sub1a"]'
        );
        expect(box.exists()).toBe(true);
        expect(box.element.closest("th")!.textContent!.trim()).toBe(
          "Select all"
        );
      });

      it("labels both axes in the corner cell and fixes the name column width", async () => {
        const grid = await openParent();
        const corner = grid.find("thead th");
        expect(corner.text()).toContain("Variables");
        expect(corner.text()).toContain("Collection events");
        expect(corner.find("[aria-hidden=true]").exists()).toBe(true);
        expect(corner.classes()).toEqual(
          expect.arrayContaining(["min-w-64", "lg:min-w-72"])
        );
        expect(firstRow(grid).find("th").classes()).toEqual(
          expect.arrayContaining(["min-w-64", "lg:min-w-72"])
        );
      });
    });

    it("puts each variable checkbox under the caret of the heading above it", async () => {
      const grid = await mountStack();
      const rem = (h: DOMWrapper<Element>) =>
        Number(
          /padding-left: ([\d.]+)rem/.exec(
            h.find("span").attributes("style") ?? ""
          )?.[1]
        );
      let heading = NaN;
      const pairs: [number, number][] = [];
      for (const h of grid.findAll("tbody th[scope=row]")) {
        if (h.attributes("colspan")) heading = rem(h);
        else if (/^v\d/.test(rowName(h))) pairs.push([rem(h), heading]);
      }
      expect(pairs.length).toBeGreaterThan(0);
      for (const [variable, above] of pairs) expect(variable).toBe(above);
      expect(pairs.some(([, above]) => above > 0)).toBe(true);
    });

    const clickHeading = async (grid: Grid, name: string) => {
      const toggle = grid.find(
        `tbody th[aria-expanded] button[aria-label$=" of ${name}"]`
      );
      if (toggle.exists()) return toggle.trigger("click");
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
            'thead th[role=columnheader]:not([data-col="0"]) span[title] > [aria-hidden=true]'
          )
          .map((h) => h.text());

      it("names each header count as participants in the event", async () => {
        const grid = await mountWith({ threshold: 15 });
        expect(
          grid
            .findAll('thead th:not([data-col="0"]) span[title]')
            .map((e) => e.attributes("title"))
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
          g.findAll("thead th[role=columnheader] [aria-hidden=true].h-4")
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
          .map((h) => h.text().split(" ·")[0]!.trim())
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
        grid
          .findAll("tbody th[aria-expanded]")
          .map((h) => h.text().replace(/\s+/g, " "))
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

    it("pins the next topic as soon as a topic opens in place, without a scroll", async () => {
      const grid = await mountFresh(
        [
          own("v1", "Sub1a"),
          ...["v5", "v6", "v7", "v8"].map((n) => own(n, "Main2")),
          own("v9", "Main3"),
        ],
        [
          { name: "Main1" },
          { name: "Sub1a", parent: { name: "Main1" } },
          { name: "Main2" },
          { name: "Main3" },
        ]
      );
      await scrollPageTo(0, 200);
      await clickHeading(grid, "Main2");
      await flushPromises();
      const pin = grid.find("[data-grid-pin]");
      expect(pin.attributes("data-pin-topic")).toBe("Main3");
      expect(pin.attributes("data-pin-floating")).toBe("true");
    });

    it("lights up the heading opened from the pin, then lets it fade", async () => {
      vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
      try {
        const grid = await mountStack();
        await scrollPageTo(0, 200);
        await grid.find("[data-grid-pin] button").trigger("click");
        await flushPromises();
        const lit = () =>
          grid
            .findAll("[data-stack-topic='Sub1b'], tbody th[aria-expanded]")
            .filter((e) => e.text().includes("Sub1b"))
            .some((e) => e.classes().includes("!bg-hover"));
        expect(lit()).toBe(true);
        vi.advanceTimersByTime(600);
        await flushPromises();
        expect(lit()).toBe(false);
      } finally {
        vi.useRealTimers();
      }
    });

    it("pins the next heading at the bottom of the screen, and none once the rest of the grid fits", async () => {
      const grid = await mountStack();
      await scrollPageTo(0, 200);
      const pin = grid.find("[data-grid-pin]");
      expect(pin.text()).toContain("Sub1b");
      await pin.find("button").trigger("click");
      await flushPromises();
      expect(window.scrollTo).toHaveBeenCalled();
      await scrollPageTo(0, 800);
      await flushPromises();
      expect(grid.find("[data-grid-pin] button").exists()).toBe(false);
    });

    it("keeps the open main topic open when the pin opens the next main topic", async () => {
      const grid = await mountStack();
      await scrollPageTo(260, 200);
      expect(grid.find("[data-grid-pin]").attributes("data-pin-topic")).toBe(
        "Main2"
      );
      await grid.find("[data-grid-pin] button").trigger("click");
      await flushPromises();
      expect(shownNames(grid)).toEqual(["v1", "v2", "v3", "v4"]);
    });

    it("keeps the open sibling open when the pinned heading opens the next one", async () => {
      const grid = await mountStack();
      await clickHeading(grid, "Sub1b");
      await flushPromises();
      expect(shownNames(grid)).toEqual(["v1", "v2"]);
      await scrollPageTo(0, 200);
      expect(grid.find("[data-grid-pin]").attributes("data-pin-topic")).toBe(
        "Sub1b"
      );
      await grid.find("[data-grid-pin] button").trigger("click");
      await flushPromises();
      expect(shownNames(grid)).toEqual(["v1", "v2", "v3"]);
    });
  });
});
