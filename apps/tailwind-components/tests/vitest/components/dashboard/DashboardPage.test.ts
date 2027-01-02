import {
  DOMWrapper,
  flushPromises,
  mount,
  type VueWrapper,
} from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import DashboardPage from "../../../../app/components/dashboard/DashboardPage.vue";
import type { IDimensionPath } from "../../../../app/utils/dashboard/dimensionNodes";
import {
  loadSampleFields,
  loadSamplePaths,
  sampleQuery,
  SAMPLE_ROOTS,
} from "../../../../app/utils/dashboard/sampleGroupBy";
import type {
  DashboardState,
  IDashboardPanel,
} from "../../../../types/dashboard";

type ChartPanel = Extract<IDashboardPanel, { kind: "chart" }>;
type PivotPanel = Extract<IDashboardPanel, { kind: "pivot" }>;
type CountPanel = Extract<IDashboardPanel, { kind: "count" }>;

const chart = (over: Partial<ChartPanel> = {}): ChartPanel => ({
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  selected: [],
  layout: { height: 4, width: 1 },
  ...over,
});

const pivot = (over: Partial<PivotPanel> = {}): PivotPanel => ({
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }],
  columns: { path: ["countries"] },
  selected: { rows: [], columns: [] },
  layout: { height: 4, width: 2 },
  ...over,
});

const count = (over: Partial<CountPanel> = {}): CountPanel => ({
  id: "p3",
  kind: "count",
  path: ["subpopulations"],
  layout: { height: 1, width: 1 },
  ...over,
});

const mounted: VueWrapper[] = [];

function mountPage(
  initial: IDashboardPanel[],
  loaders: {
    loadPaths?: (root: string) => Promise<IDimensionPath[]>;
    query?: (text: string, signal: AbortSignal) => Promise<unknown>;
  } = {},
  root: string | null = "Collections",
  extra: Record<string, unknown> = {}
) {
  const wrapper: VueWrapper = mount(DashboardPage, {
    props: {
      modelValue: { root, panels: initial, dashboard: null },
      "onUpdate:modelValue": (modelValue: DashboardState) =>
        wrapper.setProps({ modelValue }),
      query: loaders.query ?? sampleQuery,
      rootTables: SAMPLE_ROOTS,
      loadPaths: loaders.loadPaths ?? loadSamplePaths,
      loadFields: loadSampleFields,
      tableLink: (tableId: string, schemaId?: string) =>
        `/${schemaId ?? "demo"}/${tableId}`,
      ...extra,
    },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  const opener = wrapper.find("[data-fields-open]");
  if (opener.exists()) opener.trigger("click");
  return wrapper;
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const settle = async () => {
  for (let i = 0; i < 4; i++) {
    await flushPromises();
    await new Promise((done) => setTimeout(done, 0));
  }
};

const afterFocusReturn = () => new Promise((done) => setTimeout(done, 20));

const lastState = (wrapper: VueWrapper) =>
  wrapper.emitted("update:modelValue")!.at(-1)![0] as DashboardState;

const lastPanels = (wrapper: VueWrapper) => lastState(wrapper).panels;

const componentEvents = (wrapper: VueWrapper) =>
  Object.keys(wrapper.emitted()).filter((name) => name !== "click");

const totalOf = (wrapper: VueWrapper, title: string): number => {
  const section = wrapper
    .findAll("section")
    .find(
      (entry) =>
        entry.attributes("aria-label") === title ||
        entry.find("h3").text() === title
    );
  return textTotal(section);
};

const textTotal = (
  section:
    | {
        text: () => string;
        findAll: (selector: string) => { text: () => string }[];
      }
    | undefined
): number => {
  const totalLine = section
    ?.findAll("p")
    .find((p) => /^Total: \d+$/.test(p.text()));
  const line = /Total: (\d+)/.exec(totalLine?.text() ?? "");
  if (line) return Number(line[1]);
  const cells = section?.findAll("tbody tr:last-child td") ?? [];
  return Number(cells.at(-1)?.text());
};

const click = async (element: Element | undefined | null) => {
  if (!element) throw new Error("click: element not found");
  element.dispatchEvent(new MouseEvent("click", { bubbles: true }));
  await settle();
};

const pageButton = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((button) => button.text() === label)!;

const dialog = () => document.querySelector('[role="dialog"]')!;

const inDialog = (label: string) =>
  [...dialog().querySelectorAll("button")]
    .filter((button) => button.textContent?.trim() === label)
    .at(-1);

const chooseRoot = async (wrapper: VueWrapper, table: string) => {
  [
    ...document.querySelectorAll<HTMLElement>(
      "#listbox-dashboard-page-root-options li"
    ),
  ]
    .find((entry) => entry.textContent?.trim() === table)!
    .click();
  await settle();
};

const lastRoot = (wrapper: VueWrapper) => lastState(wrapper).root;

const within = (wrapper: VueWrapper, selector: string) =>
  wrapper.find(selector).element;

const treeItem = (wrapper: VueWrapper, label: string, level = 2) =>
  new DOMWrapper(document.body)
    .findAll('[role="treeitem"][data-field-key]')
    .find(
      (entry) =>
        entry.attributes("aria-level") === String(level) &&
        entry.find('[id*="-label-"]').text() === label
    )!;

async function addFromTree(wrapper: VueWrapper, label: string, level = 2) {
  await click(treeItem(wrapper, label, level).get("[data-field-add]").element);
}

function fire(element: Element, type: string): Event {
  const event = new Event(type, { bubbles: true, cancelable: true });
  Object.defineProperty(event, "dataTransfer", {
    value: { setData: () => undefined, dropEffect: "", effectAllowed: "" },
  });
  element.dispatchEvent(event);
  return event;
}

async function dropOn(wrapper: VueWrapper, label: string, target: Element) {
  const row = treeItem(wrapper, label).element;
  fire(row, "dragstart");
  fire(target, "dragover");
  await settle();
  fire(target, "drop");
  fire(row, "dragend");
  await settle();
}

const edge = (wrapper: VueWrapper, id: string, name: "rows" | "columns") =>
  wrapper.get(`[data-panel-id="${id}"] [data-drop-edge="${name}"]`).element;

const inPanel = (wrapper: VueWrapper, id: string, label: string) =>
  wrapper
    .findAll(`[data-panel-id="${id}"] button`)
    .find((button) => button.text() === label)!;

const menuOf = (wrapper: VueWrapper, id: string) =>
  wrapper.get<HTMLElement>(`[data-panel-id="${id}"] [data-panel-menu]`);

const openMenu = (wrapper: VueWrapper, id: string) =>
  click(menuOf(wrapper, id).element);

const menuItem = (name: string) =>
  [
    ...document.querySelectorAll<HTMLElement>(
      '[role="menu"] [role^="menuitem"]'
    ),
  ].find((entry) => entry.textContent?.trim() === name);

describe("a new panel", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  const menuToggle = (id: string) =>
    document.querySelector(`[data-panel-id="${id}"] [data-panel-menu]`);

  it("scrolls into view, smoothly and nearest, and takes focus, whether it comes from the Add menu or a drop", async () => {
    const scroll = vi.spyOn(HTMLElement.prototype, "scrollIntoView");
    const wrapper = mountPage([chart()]);
    await settle();
    await addFromTree(wrapper, "Design");
    await afterFocusReturn();
    expect(scroll).toHaveBeenCalledTimes(1);
    expect(scroll.mock.contexts[0]).toBe(
      wrapper.get('[data-panel-id="p2"]').element
    );
    expect(scroll).toHaveBeenCalledWith({
      behavior: "smooth",
      block: "nearest",
    });
    expect(document.activeElement).toBe(menuToggle("p2"));

    await dropOn(wrapper, "Countries", within(wrapper, "[data-drop-zone]"));
    await afterFocusReturn();
    expect(scroll).toHaveBeenCalledTimes(2);
    expect(scroll.mock.contexts[1]).toBe(
      wrapper.get('[data-panel-id="p3"]').element
    );
    expect(document.activeElement).toBe(menuToggle("p3"));
  });

  it("does not animate the scroll to a new panel under reduced motion", async () => {
    vi.stubGlobal("matchMedia", (query: string) => ({
      matches: query.includes("prefers-reduced-motion"),
      media: query,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }));
    const scroll = vi.spyOn(HTMLElement.prototype, "scrollIntoView");
    const wrapper = mountPage([chart()]);
    await settle();
    await addFromTree(wrapper, "Countries");
    await afterFocusReturn();
    expect(scroll).toHaveBeenCalledWith({
      behavior: "auto",
      block: "nearest",
    });
  });
});

describe("the drop cue and table fields", () => {
  const cue = (wrapper: VueWrapper) => wrapper.find("[data-drop-cue]");
  const result = (wrapper: VueWrapper) =>
    wrapper.find("[data-drop-cue-result]");
  const start = (wrapper: VueWrapper, label: string) =>
    fire(treeItem(wrapper, label).element, "dragstart");
  const over = async (wrapper: VueWrapper, target: Element) => {
    const event = fire(target, "dragover");
    await settle();
    return event as Event & { dataTransfer: { dropEffect: string } };
  };

  it("shows the field and the result next to the pointer for each target, outlines the target, falls back to a hint on dragleave, and goes on drop and dragend", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    start(wrapper, "Design");

    await over(wrapper, edge(wrapper, "p2", "columns"));
    expect(result(wrapper).text()).toBe("Add as column");
    expect(cue(wrapper).attributes("aria-hidden")).toBe("true");
    const column = edge(wrapper, "p2", "columns");
    expect(column.className).toContain("outline-current");
    expect(column.className).not.toContain("bg-hover");

    await over(wrapper, edge(wrapper, "p2", "rows"));
    expect(result(wrapper).text()).toBe("Add as row level");
    expect(edge(wrapper, "p2", "rows").className).toContain("outline-current");
    expect(edge(wrapper, "p2", "columns").className).not.toContain(
      "outline-current"
    );

    await over(wrapper, within(wrapper, '[data-panel-id="p1"]'));
    expect(result(wrapper).text()).toBe("New chart here");
    expect(wrapper.find("[data-drop-insert]").exists()).toBe(true);

    await over(wrapper, within(wrapper, "[data-drop-zone]"));
    expect(result(wrapper).text()).toBe("New chart");

    expect(cue(wrapper).get("[data-drop-cue-name]").text()).toBe("Design");
    fire(within(wrapper, "[data-drop-zone]"), "dragleave");
    await settle();
    expect(result(wrapper).text()).toBe("Drop on a panel or beside the panels");

    await over(wrapper, edge(wrapper, "p2", "rows"));
    fire(edge(wrapper, "p2", "rows"), "drop");
    await settle();
    expect(cue(wrapper).exists()).toBe(false);
  });

  const shortRefusal = "A table cannot group this panel";
  const TABLE = "A table cannot group this panel";
  const HERE = "New chart here";
  const TILE = "New count tile here";
  const chipRows: [string, string, string, string, string][] = [
    [
      "the empty page",
      "[data-drop-zone]",
      "New chart",
      "New count tile",
      "New chart",
    ],
    [
      "the gap beside a panel",
      "[data-panel-grid]",
      "New chart",
      "New count tile",
      "New chart",
    ],
    [
      "the room below the last row",
      "[data-drop-room]",
      "New chart",
      "New count tile",
      "New chart",
    ],
    ["a chart", '[data-panel-id="p1"]', HERE, TILE, HERE],
    ["a chart shown as count", '[data-panel-id="p4"]', HERE, TILE, HERE],
    ["a count tile", '[data-panel-id="p3"]', HERE, TILE, HERE],
    [
      "a pivot row header",
      '[data-panel-id="p2"] [data-drop-edge="rows"]',
      "Add as row level",
      TABLE,
      "Add as row level",
    ],
    [
      "a pivot column header",
      '[data-panel-id="p2"] [data-drop-edge="columns"]',
      "Add as column",
      TABLE,
      "Add as column",
    ],
    [
      "a pivot body cell",
      '[data-panel-id="p2"] tbody td',
      "Add as column",
      TABLE,
      "Add as column",
    ],
    ["a pivot shown as count", '[data-panel-id="p5"]', HERE, TILE, HERE],
  ];
  it.each(
    chipRows.flatMap(([target, selector, column, table, shown]) =>
      (
        [
          ["Design", column],
          ["Subpopulations", table],
          ["Status", shown],
        ] as const
      ).map(([field, expected]) => [target, field, expected, selector])
    )
  )(
    "over %s, dragging %s: the chip line is %s",
    async (_target, field, expected, selector) => {
      const wrapper = mountPage([
        chart(),
        pivot(),
        count(),
        chart({ id: "p4", view: "count" }),
        pivot({ id: "p5", view: "count" } as Partial<PivotPanel>),
      ]);
      await settle();
      start(wrapper, field);
      await over(wrapper, within(wrapper, "[data-drop-zone]"));
      await over(wrapper, wrapper.find(selector).element);
      expect(result(wrapper).text()).toBe(expected);
      expect(result(wrapper).classes().includes("text-invalid")).toBe(
        expected === TABLE
      );
    }
  );

  const refusal =
    "Subpopulations is a table, so it cannot group this panel. Drop it beside the panels for a count tile, or open it in the fields list and drag one of its fields.";

  it("warns in the cue while a table field hovers a table: not-allowed cursor, no outline, a hint on dragleave", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    start(wrapper, "Subpopulations");

    for (const target of [
      edge(wrapper, "p2", "rows"),
      edge(wrapper, "p2", "columns"),
      within(wrapper, '[data-panel-id="p2"] tbody td'),
    ]) {
      const event = await over(wrapper, target);
      expect(event.dataTransfer.dropEffect).toBe("none");
      expect(event.defaultPrevented).toBe(false);
      expect(result(wrapper).text()).toBe(shortRefusal);
      expect(result(wrapper).classes()).toContain("text-invalid");
      expect(cue(wrapper).attributes("aria-hidden")).toBe("true");
    }
    expect(edge(wrapper, "p2", "rows").className).not.toContain(
      "outline-current"
    );
    expect(wrapper.find("[data-drop-insert]").exists()).toBe(false);

    fire(within(wrapper, "[data-drop-zone]"), "dragleave");
    await settle();
    expect(result(wrapper).text()).toBe("Drop on a panel or beside the panels");
  });

  it("changes nothing on a drop there and announces the same text, whether the browser delivers the drop or only dragend", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    const announced = () =>
      wrapper.findAll("[role=status]").map((entry) => entry.text());
    start(wrapper, "Subpopulations");
    await over(wrapper, within(wrapper, '[data-panel-id="p2"] tbody td'));
    fire(treeItem(wrapper, "Subpopulations").element, "dragend");
    await settle();
    expect(announced()).toContain(refusal);
    expect(cue(wrapper).exists()).toBe(false);

    start(wrapper, "Subpopulations");
    const body = '[data-panel-id="p2"] tbody td';
    await over(wrapper, within(wrapper, body));
    fire(within(wrapper, body), "drop");
    await settle();
    expect(announced()).toContain(refusal);
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
  });

  const quiet = (wrapper: VueWrapper) => ({
    zone: within(wrapper, "[data-drop-zone]").className,
    panels: wrapper
      .findAll("[data-drop-target]")
      .map((entry) =>
        entry.element.closest("[data-panel-id]")!.getAttribute("data-panel-id")
      ),
    edges: wrapper
      .findAll("[data-drop-edge]")
      .filter((entry) => entry.classes().includes("outline-dashed")).length,
  });
  const allEdges = (wrapper: VueWrapper) =>
    wrapper.findAll("[data-drop-edge]").length;

  it("marks every place a plain field can go from the drag start, before the pointer reaches any, and clears on dragend", async () => {
    const wrapper = mountPage([chart(), pivot(), count()]);
    await settle();
    expect(quiet(wrapper).edges).toBe(0);
    expect(quiet(wrapper).panels).toEqual([]);
    start(wrapper, "Design");
    await settle();
    const marked = quiet(wrapper);
    expect(marked.zone).toContain("border-dashed");
    expect(marked.zone).toContain("border-current");
    expect(marked.zone).not.toContain("bg-hover");
    expect(marked.panels).toEqual(["p1", "p3"]);
    expect(marked.edges).toBe(allEdges(wrapper));
    expect(marked.edges).toBeGreaterThan(0);
    expect(cue(wrapper).exists()).toBe(false);

    fire(treeItem(wrapper, "Design").element, "dragend");
    await settle();
    expect(quiet(wrapper).edges).toBe(0);
    expect(quiet(wrapper).panels).toEqual([]);
    expect(quiet(wrapper).zone).toContain("border-transparent");
  });

  it("clears the marks when the pointer moves again after a drag that ended outside the page, where the browser sends no dragend", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    start(wrapper, "Design");
    await over(wrapper, within(wrapper, '[data-panel-id="p1"]'));
    expect(quiet(wrapper).edges).toBeGreaterThan(0);
    document.dispatchEvent(new Event("pointermove", { bubbles: true }));
    await settle();
    expect(quiet(wrapper).edges).toBe(0);
    expect(quiet(wrapper).zone).toContain("border-transparent");
    expect(cue(wrapper).exists()).toBe(false);
    expect(wrapper.find("[data-drop-insert]").exists()).toBe(false);
  });

  it("offers free room below the last panel row while a field is dragged only, and a drop there adds a chart at the end", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    expect(wrapper.find("[data-drop-room]").exists()).toBe(false);
    start(wrapper, "Design");
    await settle();
    const room = wrapper.get("[data-drop-room]");
    expect(room.classes()).toContain("border-dashed");
    expect(room.classes()).toContain("h-44");
    await over(wrapper, room.element);
    expect(result(wrapper).text()).toBe("New chart");
    expect(room.classes()).toContain("border-solid");
    fire(room.element, "drop");
    await settle();
    expect(lastPanels(wrapper).map((panel) => panel.id)).toEqual([
      "p1",
      "p2",
      "p3",
    ]);
    expect(lastPanels(wrapper).at(-1)).toMatchObject({
      kind: "chart",
      dimension: { path: ["design"] },
    });
    expect(wrapper.find("[data-drop-room]").exists()).toBe(false);
  });

  it("marks the page area and the panels a table field can be inserted before, and not the table, which refuses it", async () => {
    const wrapper = mountPage([chart(), pivot(), count()]);
    await settle();
    start(wrapper, "Subpopulations");
    await settle();
    const marked = quiet(wrapper);
    expect(marked.zone).toContain("border-current");
    expect(marked.panels).toEqual(["p1", "p3"]);
    expect(marked.edges).toBe(0);
  });

  it("swaps the quiet mark of the target under the pointer for the strong outline", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    start(wrapper, "Design");
    await over(wrapper, within(wrapper, '[data-panel-id="p1"]'));
    expect(wrapper.find("[data-drop-insert]").exists()).toBe(true);
    expect(quiet(wrapper).panels).toEqual([]);
    await over(wrapper, edge(wrapper, "p2", "columns"));
    const hovered = edge(wrapper, "p2", "columns").className;
    expect(hovered).toContain("outline-current");
    expect(hovered).not.toContain("outline-dashed");
    expect(quiet(wrapper).panels).toEqual(["p1"]);
    await over(wrapper, within(wrapper, "[data-drop-zone]"));
    expect(quiet(wrapper).zone).toContain("border-solid");
    expect(quiet(wrapper).zone).toContain("bg-hover");
  });

  it("leaves a table field dropped on the page as a count tile", async () => {
    const wrapper = mountPage([pivot()]);
    await settle();
    start(wrapper, "Subpopulations");
    const page = await over(wrapper, within(wrapper, "[data-drop-zone]"));
    expect(page.dataTransfer.dropEffect).toBe("copy");
    expect(page.defaultPrevented).toBe(true);
    expect(result(wrapper).text()).toBe("New count tile");
    fire(within(wrapper, "[data-drop-zone]"), "drop");
    await settle();
    expect(lastPanels(wrapper).at(-1)).toMatchObject({ kind: "count" });
  });
});

describe("adding panels", () => {
  it("adds a chart through the fields list, and a column to a pivot table on the same root by a drop", async () => {
    const wrapper = mountPage([
      pivot({ id: "p1", columns: undefined, layout: { height: 2, width: 2 } }),
    ]);
    await settle();
    await addFromTree(wrapper, "Status");
    await dropOn(wrapper, "Countries", edge(wrapper, "p1", "columns"));
    expect(lastPanels(wrapper)).toEqual([
      pivot({ id: "p1", layout: { height: 2, width: 2 } }),
      chart({ id: "p2", layout: { height: 2, width: 1 } }),
    ]);
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(60);
  });

  it("emits only the page state, and keeps the zoom offset out of it", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    await click(wrapper.find('g[data-group="Other groups"] path').element);
    expect(wrapper.text()).toContain("Back");
    expect(componentEvents(wrapper)).toEqual([]);

    await click(wrapper.find('g[data-group="Lost"] path').element);
    expect(componentEvents(wrapper)).toEqual(["update:modelValue"]);
    expect(lastPanels(wrapper)).toEqual([
      chart({ view: "chart", selected: ["Lost"] }),
    ]);
  });

  it("shows a dimension that sits behind a ref when the URL holds one", async () => {
    const wrapper = mountPage([
      chart({
        dimension: { path: ["subpopulations", "status"] },
      }),
    ]);
    await settle();
    expect(
      totalOf(
        wrapper,
        "Count of collections grouped by Subpopulations › Status"
      )
    ).toBe(60);
  });
});

describe("a dimension that cannot be shown", () => {
  it("says so with the column labels, and names the dimension that is missing in a pivot", async () => {
    const wrapper = mountPage([
      pivot({
        columns: { path: ["subpopulations", "countries", "extra"] },
      }),
    ]);
    await settle();
    expect(wrapper.text()).toContain(
      "Column Subpopulations › Countries › extra cannot be found"
    );
    expect(wrapper.text()).not.toContain("no longer in");
  });

  it("keeps the move handle and Remove for a pivot whose dimensions did not load, and no menu", async () => {
    const wrapper = mountPage([
      pivot({
        rows: [{ path: ["design"] }, { path: ["status"] }],
        columns: { path: ["subpopulations", "countries", "extra"] },
      }),
    ]);
    await settle();
    const box = wrapper.get('[data-panel-id="p2"]');
    expect(box.find("[data-move-handle]").exists()).toBe(true);
    expect(box.find("[data-panel-menu]").exists()).toBe(false);
    expect(inPanel(wrapper, "p2", "Remove").exists()).toBe(true);
  });
});

describe("a panel on a column that cannot be found", () => {
  const lost = () =>
    chart({ id: "p9", dimension: { path: ["gone"] }, view: "chart" });

  it("says which column, with Remove in the panel, and still loads the other panels", async () => {
    const wrapper = mountPage([chart(), lost(), count()]);
    await settle();
    const section = wrapper.find('[data-panel-id="p9"]');
    expect(section.text()).toContain("Column gone cannot be found");
    expect(section.findAll("button").map((button) => button.text())).toContain(
      "Remove"
    );
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
    expect(wrapper.find('[data-panel-id="p3"]').text()).toContain("90");
  });

  it("drops only that panel on Remove", async () => {
    const wrapper = mountPage([chart(), lost(), count()]);
    await settle();
    const remove = wrapper
      .find('[data-panel-id="p9"]')
      .findAll("button")
      .find((button) => button.text() === "Remove");
    await click(remove?.element);
    expect(lastPanels(wrapper)).toEqual([chart(), count()]);
  });

  it("queries the other panels without the panel that is lost", async () => {
    const asked: string[] = [];
    const wrapper = mountPage([chart(), lost()], {
      query: async (text: string) => {
        asked.push(text);
        return sampleQuery(text);
      },
    });
    await settle();
    expect(asked.length).toBeGreaterThan(0);
    expect(asked.some((text) => text.includes("gone"))).toBe(false);
    expect(wrapper.text()).toContain("Column gone cannot be found");
  });
});

describe("a root table that is gone", () => {
  it("names the root table in every panel, also the root count tile, and not an empty column", async () => {
    const wrapper = mountPage(
      [chart(), count({ id: "p4", path: [] })],
      {},
      "Removed"
    );
    await settle();
    for (const id of ["p1", "p4"]) {
      const text = wrapper.find(`[data-panel-id="${id}"]`).text();
      expect(text).toContain("The root table Removed cannot be found");
      expect(text).not.toContain("Column");
    }
  });
});

describe("a panel the user cannot count", () => {
  it("shows its own error and leaves the other panels loaded", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    const wrapper = mountPage(
      [chart(), pivot({ id: "p2", columns: undefined })],
      {
        query: async (text: string) => {
          if (text.includes("design")) {
            throw new Error("No permission to count Collections by design");
          }
          return sampleQuery(text);
        },
      }
    );
    await settle();
    expect(wrapper.find('[data-panel-id="p2"]').text()).toContain(
      "No permission to count Collections by design"
    );
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
  });
});

describe("linked panels", () => {
  it("counts a panel within the other panels' selections, both ways", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(60);

    await click(wrapper.get('g[data-group="Active"] path').element);
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(12);
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);

    await click(
      wrapper
        .findAll("button[aria-pressed]")
        .find((b) => b.text() === "Cohort")!.element
    );
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(24);
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(12);
  });
});

const chipButtons = (wrapper: VueWrapper) =>
  wrapper.findAll("button[aria-label^='Remove filter']");
const chips = (wrapper: VueWrapper) =>
  chipButtons(wrapper).map((b) => {
    const label = b.attributes("aria-label")!.replace("Remove filter: ", "");
    return `${label} ${b.text().slice(label.length)}`;
  });

describe("active filters", () => {
  it("shows one chip per dimension, with the number of values when there are several", async () => {
    const wrapper = mountPage([
      chart({ selected: ["Active", "Planned"] }),
      pivot({
        selected: { rows: ["Longitudinal"], columns: ["Netherlands"] },
      }),
    ]);
    await settle();
    expect(chips(wrapper)).toEqual([
      "Status 2",
      "Design Longitudinal",
      "Countries Netherlands",
    ]);
    expect(chipButtons(wrapper).map((b) => b.attributes("aria-label"))).toEqual(
      [
        "Remove filter: Status",
        "Remove filter: Design",
        "Remove filter: Countries",
      ]
    );
  });

  it("shows the label of a keyed group", async () => {
    const keyed = async (text: string) =>
      text.includes("{status:{name:ASC}}")
        ? {
            Collections_groupBy: [
              {
                _count: 5,
                status: { _key_code: "NL", name: "Netherlands" },
              },
            ],
          }
        : sampleQuery(text);
    const wrapper = mountPage([chart({ selected: ["NL"] })], { query: keyed });
    await settle();
    expect(chips(wrapper)).toEqual(["Status Netherlands"]);
  });

  it("shows the label of a keyed pivot row", async () => {
    const keyed = async (text: string) =>
      text.includes("{design:{name:ASC}}")
        ? {
            Collections_groupBy: [
              { _count: 5, design: { _key_code: "LG", name: "Longitudinal" } },
            ],
          }
        : sampleQuery(text);
    const wrapper = mountPage(
      [pivot({ selected: { rows: ["LG"], columns: [] } })],
      { query: keyed }
    );
    await settle();
    expect(chips(wrapper)).toEqual(["Design Longitudinal"]);
  });

  it("clears the whole selection of one dimension when its chip is removed, and only that one", async () => {
    const wrapper = mountPage([
      chart({ selected: ["Active", "Planned"] }),
      pivot({
        selected: { rows: ["Longitudinal"], columns: ["Netherlands"] },
      }),
    ]);
    await settle();
    const before = wrapper.emitted("update:modelValue")?.length ?? 0;

    await click(chipButtons(wrapper)[0]!.element);
    expect(wrapper.emitted("update:modelValue")?.length).toBe(before + 1);
    expect(lastPanels(wrapper)).toEqual([
      chart(),
      pivot({
        selected: { rows: ["Longitudinal"], columns: ["Netherlands"] },
      }),
    ]);

    await click(chipButtons(wrapper)[0]!.element);
    expect(lastPanels(wrapper)).toEqual([
      chart(),
      pivot({ selected: { rows: [], columns: ["Netherlands"] } }),
    ]);
    expect(chips(wrapper)).toEqual(["Countries Netherlands"]);

    await click(chipButtons(wrapper)[0]!.element);
    expect(lastPanels(wrapper)).toEqual([chart(), pivot()]);
    expect(chipButtons(wrapper)).toHaveLength(0);
  });
});

describe("clearing all filters", () => {
  it("removes every selection of every panel in one state change", async () => {
    const wrapper = mountPage([
      chart({ selected: ["Active", "Planned"] }),
      pivot({ selected: { rows: ["Longitudinal"], columns: [] } }),
    ]);
    await settle();
    const before = wrapper.emitted("update:modelValue")?.length ?? 0;

    await click(
      [...wrapper.findAll("button")].find(
        (button) => button.text() === "Clear all filters"
      )?.element
    );

    expect(wrapper.emitted("update:modelValue")?.length).toBe(before + 1);
    expect(lastPanels(wrapper)).toEqual([chart(), pivot()]);
    expect(chipButtons(wrapper)).toHaveLength(0);
  });
});

describe("changing and removing panels", () => {
  it("removes a panel from its menu", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await openMenu(wrapper, "p1");
    await click(menuItem("Remove panel"));
    expect(lastPanels(wrapper)).toEqual([pivot()]);
    expect(wrapper.findAll("section[aria-label='Status']")).toHaveLength(0);
  });
});

describe("loading the paths of the root", () => {
  it("loads each root once, also when the user goes back to it", async () => {
    const loaded: string[] = [];
    const wrapper = mountPage(
      [chart(), pivot()],
      {
        loadPaths: async (root) => {
          loaded.push(root);
          return loadSamplePaths(root);
        },
      },
      "Collections"
    );
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await click(inDialog("Change root table"));
    await chooseRoot(wrapper, "Collections");
    await settle();
    expect(loaded).toEqual(["Collections", "Subpopulations"]);
  });

  it("shows the failure in the panels that wait for the root, and loads again on try again", async () => {
    let count = 0;
    const wrapper = mountPage([chart()], {
      loadPaths: async (root) => {
        if (++count === 1) throw new Error("Table is busy");
        return loadSamplePaths(root);
      },
    });
    await settle();
    expect(wrapper.get('[data-panel-id="p1"]').text()).toContain(
      "Table is busy"
    );
    await click(inPanel(wrapper, "p1", "Try again").element);
    await settle();
    expect(count).toBe(2);
    expect(wrapper.get('[data-panel-id="p1"]').text()).not.toContain(
      "Table is busy"
    );
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
  });
});

const inPage = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((button) => button.text() === label)?.element;

const panelCount = (wrapper: VueWrapper) =>
  wrapper.findAll("[data-panel-id]").length;

const rootSelect = (wrapper: VueWrapper) =>
  wrapper.find<HTMLElement>("#dashboard-page-root");

describe("clearing the dashboard", () => {
  const clearButton = (wrapper: VueWrapper) =>
    wrapper.get<HTMLButtonElement>("[data-dashboard-clear]");
  const saved = {
    root: "Collections",
    panels: [chart(), pivot()],
    dashboard: "Mine",
  };

  it("is disabled while there are no panels, and enabled with panels", async () => {
    const empty = mountPage([]);
    await settle();
    expect(clearButton(empty).element.disabled).toBe(true);
    const filled = mountPage([chart()]);
    await settle();
    expect(clearButton(filled).element.disabled).toBe(false);
  });

  it("asks first, and changes nothing until the user confirms", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await click(clearButton(wrapper).element);
    const ask = document.querySelector("#dashboard-clear")!;
    expect(ask.getAttribute("role")).toBe("dialog");
    expect(ask.textContent).toContain("2 panels");
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(panelCount(wrapper)).toBe(2);
  });

  it("keeps the panels when the user cancels", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await click(clearButton(wrapper).element);
    await click(inDialog("Keep panels"));
    expect(document.querySelector("#dashboard-clear")).toBeNull();
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(panelCount(wrapper)).toBe(2);
  });

  it("removes every panel on confirm, and keeps the root table and the open saved dashboard", async () => {
    const wrapper = mountPage([], {}, "Collections", { modelValue: saved });
    await settle();
    await click(clearButton(wrapper).element);
    await click(inDialog("Clear dashboard"));
    expect(wrapper.emitted("update:modelValue")).toHaveLength(1);
    expect(lastState(wrapper)).toEqual({
      root: "Collections",
      panels: [],
      dashboard: "Mine",
    });
    expect(panelCount(wrapper)).toBe(0);
    expect(document.querySelector("#dashboard-clear")).toBeNull();
  });
});

describe("the root table", () => {
  it("is picked with a labelled select at the top that lists the root tables", async () => {
    const wrapper = mountPage([]);
    await settle();
    const select = rootSelect(wrapper);
    expect(select.attributes("role")).toBe("combobox");
    expect(wrapper.find(`label[for="${select.element.id}"]`).text()).toBe(
      "Root table"
    );
    expect(select.text()).toContain("Collections");
    expect(
      wrapper
        .findAll("#listbox-dashboard-page-root-options li")
        .map((entry) => entry.text())
    ).toEqual(SAMPLE_ROOTS.map((table) => table.label));
  });

  it("changes the root of an empty page at once, without asking", async () => {
    const wrapper = mountPage([]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    expect(lastState(wrapper)).toEqual({
      root: "Subpopulations",
      panels: [],
      dashboard: null,
    });
    expect(document.querySelector("#dashboard-root-change")).toBeNull();
  });

  it("asks on the page before it changes the root while panels exist, and changes nothing yet", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    const ask = document.querySelector("#dashboard-root-change")!;
    expect(ask.getAttribute("role")).toBe("dialog");
    expect(ask.getAttribute("aria-modal")).toBe("true");
    expect(ask.querySelector("h2")?.textContent).toContain(
      "Change the root table?"
    );
    expect(ask.textContent).toContain("Subpopulations");
    expect(ask.textContent).toContain("2 panels");
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(panelCount(wrapper)).toBe(2);
  });

  it("moves focus into the dialog, and back to the select after either answer or Escape", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await afterFocusReturn();
    expect(document.activeElement).toBe(inDialog("Change root table"));
    await click(inDialog("Keep Collections"));
    await afterFocusReturn();
    expect(document.activeElement).toBe(rootSelect(wrapper).element);
    await chooseRoot(wrapper, "Subpopulations");
    window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    await settle();
    await afterFocusReturn();
    expect(document.querySelector("#dashboard-root-change")).toBeNull();
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(document.activeElement).toBe(rootSelect(wrapper).element);
    await chooseRoot(wrapper, "Subpopulations");
    await click(inDialog("Change root table"));
    await afterFocusReturn();
    expect(document.activeElement).toBe(rootSelect(wrapper).element);
  });

  it("emits one new state with the new root and no panels when the user confirms", async () => {
    const wrapper = mountPage([chart({ selected: ["Active"] }), pivot()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await click(inDialog("Change root table"));
    expect(wrapper.emitted("update:modelValue")).toHaveLength(1);
    expect(lastState(wrapper)).toEqual({
      root: "Subpopulations",
      panels: [],
      dashboard: null,
    });
    expect(document.querySelector("#dashboard-root-change")).toBeNull();
    expect(chipButtons(wrapper)).toHaveLength(0);
    expect(panelCount(wrapper)).toBe(0);
  });

  it("keeps the root and the panels when the user cancels", async () => {
    const wrapper = mountPage([chart({ selected: ["Active"] }), pivot()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await click(inDialog("Keep Collections"));
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(document.querySelector("#dashboard-root-change")).toBeNull();
    expect(rootSelect(wrapper).text()).toContain("Collections");
    expect(panelCount(wrapper)).toBe(2);
  });

  it("drops the question when the panels go away or the root changes from outside", async () => {
    const wrapper = mountPage([chart()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await wrapper.setProps({
      modelValue: { root: "Collections", panels: [], dashboard: null },
    });
    expect(document.querySelector("#dashboard-root-change")).toBeNull();

    await wrapper.setProps({
      modelValue: { root: "Collections", panels: [chart()], dashboard: null },
    });
    await chooseRoot(wrapper, "Subpopulations");
    await wrapper.setProps({
      modelValue: {
        root: "Subpopulations",
        panels: [chart()],
        dashboard: null,
      },
    });
    expect(document.querySelector("#dashboard-root-change")).toBeNull();
  });

  it("forgets the group labels of the old root", async () => {
    const keyed = async (text: string) =>
      text.includes("Collections_groupBy") &&
      text.includes("{status:{name:ASC}}")
        ? {
            Collections_groupBy: [
              { _count: 5, status: { _key_code: "NL", name: "Netherlands" } },
            ],
          }
        : sampleQuery(text);
    const wrapper = mountPage([chart({ selected: ["NL"] })], { query: keyed });
    await settle();
    expect(chips(wrapper)).toEqual(["Status Netherlands"]);
    await wrapper.setProps({
      modelValue: {
        root: "Subpopulations",
        panels: [chart({ selected: ["NL"] })],
        dashboard: null,
      },
    });
    await settle();
    expect(chips(wrapper)).toEqual(["Status NL"]);
  });

  it("says when the root is not a table, and shows no fields list to add from", async () => {
    const wrapper = mountPage([], {}, "Bogus");
    await settle();
    expect(wrapper.text()).toContain(
      "Table Bogus does not exist or has no counts. Pick another root table."
    );
    expect(wrapper.find("aside").exists()).toBe(false);
  });

  it("opens empty without a root, and has no fields list to add from until one is picked", async () => {
    const wrapper = mountPage([], {}, null);
    await settle();
    expect(wrapper.find("aside").exists()).toBe(false);
    expect(wrapper.text()).toContain("Pick a root table");
    await chooseRoot(wrapper, "Collections");
    expect(lastRoot(wrapper)).toBe("Collections");
  });
});

describe("the opened dashboard", () => {
  const open = (wrapper: VueWrapper, panels: IDashboardPanel[]) =>
    wrapper.setProps({
      modelValue: { root: "Collections", panels, dashboard: "Overview" },
    });

  it("is cleared by a change of root table on an empty page", async () => {
    const wrapper = mountPage([]);
    await open(wrapper, []);
    await chooseRoot(wrapper, "Subpopulations");
    expect(lastState(wrapper).dashboard).toBeNull();
  });

  it("is cleared when the user confirms a change of root table", async () => {
    const wrapper = mountPage([chart()]);
    await open(wrapper, [chart()]);
    await chooseRoot(wrapper, "Subpopulations");
    await click(inDialog("Change root table"));
    expect(lastState(wrapper)).toEqual({
      root: "Subpopulations",
      panels: [],
      dashboard: null,
    });
  });

  it("stays when all filters are cleared", async () => {
    const wrapper = mountPage([chart({ selected: ["Active"] })]);
    await open(wrapper, [chart({ selected: ["Active"] })]);
    await click(inPage(wrapper, "Clear all filters"));
    expect(lastState(wrapper)).toEqual({
      root: "Collections",
      panels: [chart()],
      dashboard: "Overview",
    });
  });

  it("puts the dashboards slot, the root table and the Add to dashboard button in one row, in that order", async () => {
    const wrapper = mount(DashboardPage, {
      props: {
        modelValue: { root: "Collections", panels: [], dashboard: null },
        query: sampleQuery,
        rootTables: SAMPLE_ROOTS,
        loadPaths: loadSamplePaths,
        loadFields: loadSampleFields,
        tableLink: () => "",
      },
      slots: { dashboards: '<div id="dashboards-here">Dashboard</div>' },
      attachTo: document.body,
    });
    mounted.push(wrapper);
    await settle();
    const slot = wrapper.get("#dashboards-here").element;
    const root = wrapper.get("#dashboard-page-root").element;
    const add = wrapper.get("[data-fields-open]").element;
    const follows = (first: Element, second: Element) =>
      !!(
        first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING
      );
    expect(follows(slot, root)).toBe(true);
    expect(follows(root, add)).toBe(true);
    const row = slot.parentElement!;
    expect(row.contains(root)).toBe(true);
    expect(row.contains(add)).toBe(true);
  });
});

describe("editing a panel in place", () => {
  const headerOf = (wrapper: VueWrapper, id: string) =>
    wrapper.get(`[data-panel-id="${id}"] header`);
  const switchTo = async (wrapper: VueWrapper, id: string, name: string) => {
    await openMenu(wrapper, id);
    await click(menuItem(name));
  };
  const viewItem = async (
    wrapper: VueWrapper,
    id: string,
    name: "chart" | "table" = "chart"
  ) => {
    await openMenu(wrapper, id);
    return document.querySelector<HTMLElement>(
      `[role="menu"] [data-menu="view-${name}"]`
    )!;
  };
  const closeMenu = async () => {
    document
      .querySelector('[role="menu"] [role="menuitem"]')!
      .dispatchEvent(
        new KeyboardEvent("keydown", { key: "Escape", bubbles: true })
      );
    await settle();
  };
  const table = (over: Partial<PivotPanel> = {}) =>
    pivot({
      id: "p1",
      columns: undefined,
      layout: { height: 4, width: 1 },
      ...over,
    });

  it("has no Add panel button, no pencil and no dialog, and says how to add instead", async () => {
    const wrapper = mountPage([]);
    await settle();
    expect(
      wrapper.findAll("button").some((button) => button.text() === "Add panel")
    ).toBe(false);
    expect(wrapper.text()).toContain("Drag a field from the fields list");
    expect(wrapper.text()).toContain("move icon");
    const filled = mountPage([chart(), pivot(), count()]);
    await settle();
    expect(filled.find("[data-panel-edit]").exists()).toBe(false);
    expect(document.querySelector('[role="dialog"]')).toBeNull();
  });

  it("keeps the header to the title, the move handle and the menu button, with vertical dots", async () => {
    const wrapper = mountPage([chart()]);
    await settle();
    const header = headerOf(wrapper, "p1");
    expect(header.find("[data-move-handle]").exists()).toBe(true);
    expect(header.find("h3").text()).toBe(
      "Count of collections grouped by Status"
    );
    const buttons = header.findAll("button");
    expect(buttons).toHaveLength(1);
    expect(buttons[0]!.attributes("aria-label")).toBe(
      "Panel options for Status"
    );
    expect(buttons[0]!.text()).not.toContain("⋯");
    expect(buttons[0]!.find("svg").exists()).toBe(true);
    expect(header.find("img").exists()).toBe(false);
  });

  it("keeps the drag icon as the move handle, with no logo and no arrows", async () => {
    const wrapper = mountPage([chart()]);
    await settle();
    const header = headerOf(wrapper, "p1");
    const handle = header.get("[data-move-handle]");
    expect(handle.attributes("title")).toBe("Drag to move");
    expect(handle.classes()).toContain("cursor-grab");
    expect(handle.attributes("aria-hidden")).toBe("true");
    expect(handle.find("svg, [class*=icon]").exists()).toBe(true);
    expect(header.find("[data-move-arrows]").exists()).toBe(false);
  });

  it("gives a count tile the menu and no view item", async () => {
    const wrapper = mountPage([count()]);
    await settle();
    await openMenu(wrapper, "p3");
    expect(menuItem("Show as table")).toBeUndefined();
    expect(menuItem("Show as chart")).toBeUndefined();
    expect(menuItem("Show query")).toBeDefined();
    expect(menuItem("Remove panel")).toBeDefined();
    expect(menuItem("Hide empty rows and columns")).toBeUndefined();
  });

  describe("the view item in the menu", () => {
    it("turns a chart into a table with its one dimension as row level 1, keeping its selection, position and size", async () => {
      const wrapper = mountPage([
        chart({ selected: ["Active"], layout: { height: 2, width: 3 } }),
        count(),
      ]);
      await settle();
      await switchTo(wrapper, "p1", "Show as table");
      expect(lastPanels(wrapper)).toEqual([
        {
          id: "p1",
          kind: "pivot",
          rows: [{ path: ["status"] }],
          selected: { rows: ["Active"], columns: [] },
          layout: { height: 2, width: 3 },
        },
        count(),
      ]);
      expect(wrapper.get('[data-panel-id="p1"]').find("table").exists()).toBe(
        true
      );
      await openMenu(wrapper, "p1");
      expect(menuItem("Show as chart")).toBeDefined();
      expect(menuItem("Show as table")).toBeUndefined();
    });

    it("turns a table of one row level and no column back into a chart, keeping its selection", async () => {
      const wrapper = mountPage([
        table({
          rows: [{ path: ["status"] }],
          selected: { rows: ["Lost"], columns: [] },
          hideEmpty: true,
        }),
      ]);
      await settle();
      await switchTo(wrapper, "p1", "Show as chart");
      expect(lastPanels(wrapper)).toEqual([
        chart({ selected: ["Lost"], layout: table().layout }),
      ]);
    });

    it("keeps the size between chart and table, gives the count size for count, and the default size when it leaves count", async () => {
      const wrapper = mountPage([chart({ layout: { height: 4, width: 3 } })]);
      await settle();
      const layoutOfP1 = () => lastPanels(wrapper)[0]!.layout;
      await switchTo(wrapper, "p1", "Show as table");
      expect(layoutOfP1()).toEqual({ height: 4, width: 3 });
      await switchTo(wrapper, "p1", "Show as count");
      expect(layoutOfP1()).toEqual({ height: 1, width: 1 });
      await switchTo(wrapper, "p1", "Show as table");
      expect(layoutOfP1()).toEqual({ height: 2, width: 1 });
      await switchTo(wrapper, "p1", "Show as count");
      await switchTo(wrapper, "p1", "Show as chart");
      expect(layoutOfP1()).toEqual({ height: 2, width: 1 });
    });

    it("puts the view item first, with a separator after it", async () => {
      const wrapper = mountPage([pivot()]);
      await settle();
      await openMenu(wrapper, "p2");
      const menu = document.querySelector('[role="menu"]')!;
      expect(menu.children[0]!.getAttribute("data-menu")).toBe("view-chart");
      expect(menu.children[1]!.getAttribute("data-menu")).toBe("view-count");
      expect(menu.children[2]!.getAttribute("role")).toBe("separator");
    });

    it("disables Show as chart on a table with more than one dimension, says why, and changes nothing when it is pressed", async () => {
      const wrapper = mountPage([pivot()]);
      await settle();
      const item = await viewItem(wrapper, "p2");
      expect(item.textContent).toContain("Show as chart");
      expect(item.getAttribute("aria-disabled")).toBe("true");
      const reason = item.querySelector("[data-chart-reason]")!;
      expect(reason.textContent).toContain("Remove the other dimensions");
      expect(item.getAttribute("aria-describedby")).toBe(reason.id);
      await click(item);
      expect(wrapper.emitted("update:modelValue")).toBeUndefined();
      expect(document.querySelector('[role="menu"]')).not.toBeNull();
    });

    it("is a button in the menu, so the keyboard reaches and presses it", async () => {
      const wrapper = mountPage([chart()]);
      await settle();
      const item = await viewItem(wrapper, "p1", "table");
      expect(item.tagName).toBe("BUTTON");
      expect(item.hasAttribute("tabindex")).toBe(false);
      await click(item);
      expect(lastPanels(wrapper)[0]).toMatchObject({ kind: "pivot" });
    });
  });

  describe("<empty> hidden on request", () => {
    it("keeps the records with no value by default, drops them from the panel that hides <empty> only, and Show brings them back", async () => {
      const wrapper = mountPage([
        chart(),
        chart({ id: "p4", dimension: { path: ["design"] } }),
      ]);
      await settle();
      const total = (id: string) =>
        textTotal(wrapper.find(`[data-panel-id="${id}"]`));
      const all = [total("p1"), total("p4")];

      await openMenu(wrapper, "p1");
      await click(menuItem("Hide <empty>"));
      expect(lastPanels(wrapper)[0]).toMatchObject({ hideNone: true });
      expect(lastPanels(wrapper)[1]).not.toHaveProperty("hideNone");
      expect(total("p1")).toBeLessThan(all[0]!);
      expect(total("p4")).toBe(all[1]);

      await openMenu(wrapper, "p1");
      expect(menuItem("Hide <empty>")).toBeUndefined();
      await click(menuItem("Show <empty>"));
      expect(lastPanels(wrapper)[0]).not.toHaveProperty("hideNone");
      expect(total("p1")).toBe(all[0]);
    });
  });

  describe("the count view", () => {
    const tileOf = (wrapper: VueWrapper, id: string) =>
      wrapper.get(`[data-panel-id="${id}"]`);

    it("shows a chart as one number, the count of root rows, linked to the root table, and brings the chart back with its selection", async () => {
      const original = chart({ selected: ["Active"] });
      const wrapper = mountPage([original, pivot()]);
      await settle();
      await switchTo(wrapper, "p1", "Show as count");
      expect(lastPanels(wrapper)[0]).toEqual({
        ...original,
        view: "count",
        layout: { height: 1, width: 1 },
      });
      const box = tileOf(wrapper, "p1");
      expect(box.find("g[data-group]").exists()).toBe(false);
      expect(box.get("h3").text()).toBe("Collections");
      expect(box.get("a").text()).toContain("60");
      expect(box.get("a").attributes("href")).toBe("/demo/Collections");
      await switchTo(wrapper, "p1", "Show as chart");
      expect(lastPanels(wrapper)[0]).toEqual({
        ...original,
        layout: { height: 2, width: 1 },
      });
      expect(tileOf(wrapper, "p1").find("g[data-group]").exists()).toBe(true);
    });

    it("shows a table as a count and back with its levels, column, selection and options", async () => {
      const original = pivot({
        hideEmpty: true,
        hideSubtotals: true,
        selected: { rows: ["Longitudinal"], columns: [] },
      });
      const wrapper = mountPage([original]);
      await settle();
      await switchTo(wrapper, "p2", "Show as count");
      expect(lastPanels(wrapper)[0]).toEqual({
        ...original,
        view: "count",
        layout: { height: 1, width: 1 },
      });
      expect(tileOf(wrapper, "p2").find("table").exists()).toBe(false);
      await switchTo(wrapper, "p2", "Show as table");
      expect(lastPanels(wrapper)[0]).toEqual({
        ...original,
        layout: { height: 2, width: 1 },
      });
      expect(tileOf(wrapper, "p2").find("table").exists()).toBe(true);
    });

    it("follows the selections of the other panels, and does not filter them with its own", async () => {
      const wrapper = mountPage([
        chart({ selected: ["Active"], view: "count" }),
        pivot({ id: "p2", columns: undefined }),
      ]);
      await settle();
      expect(chips(wrapper)).toEqual([]);
      expect(tileOf(wrapper, "p1").get("a").text()).toContain("60");
      const selectable = wrapper.findAll(
        '[data-panel-id="p2"] tbody th button[aria-pressed]'
      );
      await click(selectable[0]!.element);
      expect(chips(wrapper)).toHaveLength(1);
      expect(tileOf(wrapper, "p1").get("a").text()).not.toContain("60");
    });

    it("leaves only the other views, Show query and Remove in the menu of a table in count view", async () => {
      const wrapper = mountPage([
        pivot({
          rows: [{ path: ["design"] }, { path: ["status"] }],
          hideEmpty: true,
          selected: { rows: ["Longitudinal"], columns: [] },
          view: "count",
        }),
      ]);
      await settle();
      await openMenu(wrapper, "p2");
      const names = [
        ...document.querySelectorAll('[role="menu"] [role^="menuitem"]'),
      ].map((item) => item.getAttribute("data-menu"));
      expect(names).toEqual([
        "view-chart",
        "view-table",
        "hide-none",
        "show-query",
        "remove",
      ]);
    });
  });

  describe("a drop follows the view", () => {
    it("turns a chart switched to Table into a pivot when a field lands on its column header, and adds a level on its row header", async () => {
      const wrapper = mountPage([chart()]);
      await settle();
      await switchTo(wrapper, "p1", "Show as table");
      await dropOn(wrapper, "Countries", edge(wrapper, "p1", "columns"));
      expect(lastPanels(wrapper)[0]).toMatchObject({
        kind: "pivot",
        rows: [{ path: ["status"] }],
        columns: { path: ["countries"] },
      });
      await dropOn(wrapper, "Design", edge(wrapper, "p1", "rows"));
      expect(lastPanels(wrapper)[0]).toMatchObject({
        rows: [{ path: ["status"] }, { path: ["design"] }],
        columns: { path: ["countries"] },
      });
      expect(
        (await viewItem(wrapper, "p1")).getAttribute("aria-disabled")
      ).toBe("true");
      await closeMenu();
    });

    it("sets the column of a table when a field lands on it away from its headers", async () => {
      const wrapper = mountPage([pivot()]);
      await settle();
      await dropOn(
        wrapper,
        "Status",
        within(wrapper, '[data-panel-id="p2"] h3')
      );
      expect(lastPanels(wrapper)).toMatchObject([
        { id: "p2", kind: "pivot", columns: { path: ["status"] } },
      ]);
    });
  });

  describe("the cross on a dimension", () => {
    const cross = (wrapper: VueWrapper, id: string, name: string) =>
      wrapper
        .findAll(`[data-panel-id="${id}"] thead button`)
        .find((button) => button.text() === name)!;

    it("removes a row level, keeps the others and clears the selection when it was level 1", async () => {
      const wrapper = mountPage([
        pivot({
          rows: [{ path: ["design"] }, { path: ["status"] }],
          selected: { rows: ["Cohort"], columns: ["NL"] },
        }),
      ]);
      await settle();
      await click(cross(wrapper, "p2", "Remove row level Status").element);
      expect(lastPanels(wrapper)[0]).toMatchObject({
        rows: [{ path: ["design"] }],
        selected: { rows: ["Cohort"], columns: ["NL"] },
      });
      await click(cross(wrapper, "p2", "Remove row level Design").element);
      expect(lastPanels(wrapper)[0]).toMatchObject({
        rows: [{ path: ["countries"] }],
        selected: { rows: ["NL"], columns: [] },
      });
      expect(lastPanels(wrapper)[0]).not.toHaveProperty("columns");
    });

    it("removes the column and its selection", async () => {
      const wrapper = mountPage([
        pivot({ selected: { rows: [], columns: ["NL"] } }),
      ]);
      await settle();
      await click(cross(wrapper, "p2", "Remove column Countries").element);
      expect(lastPanels(wrapper)[0]).not.toHaveProperty("columns");
      expect(lastPanels(wrapper)[0]).toMatchObject({
        selected: { rows: [], columns: [] },
      });
    });

    it("leaves an empty table with its place and size when nothing is left, and takes a field dropped on it", async () => {
      const wrapper = mountPage([table({ rows: [{ path: ["design"] }] })]);
      await settle();
      await click(cross(wrapper, "p1", "Remove row level Design").element);
      expect(lastPanels(wrapper)).toEqual([
        table({ rows: [], selected: { rows: [], columns: [] } }),
      ]);
      const box = wrapper.get('[data-panel-id="p1"]');
      expect(box.find("[data-empty-table]").exists()).toBe(true);
      expect(box.find("table").exists()).toBe(false);
      expect(
        (await viewItem(wrapper, "p1")).getAttribute("aria-disabled")
      ).toBe("true");
      await closeMenu();

      await dropOn(wrapper, "Status", box.element);
      expect(lastPanels(wrapper)).toMatchObject([
        { id: "p1", kind: "pivot", rows: [{ path: ["status"] }] },
      ]);
      expect(wrapper.get('[data-panel-id="p1"]').find("table").exists()).toBe(
        true
      );
    });

    it("drops the selection chip of a dimension that was removed", async () => {
      const wrapper = mountPage([
        pivot({ selected: { rows: [], columns: ["NL"] } }),
      ]);
      await settle();
      expect(chipButtons(wrapper)).toHaveLength(1);
      await click(cross(wrapper, "p2", "Remove column Countries").element);
      expect(chipButtons(wrapper)).toHaveLength(0);
    });
  });

  describe("the panel menu", () => {
    it("offers no hide-empty choice on a chart", async () => {
      const wrapper = mountPage([chart()]);
      await settle();
      await openMenu(wrapper, "p1");
      expect(menuItem("Hide empty rows and columns")).toBeUndefined();
    });

    it("sets and clears hide-empty on a table, and shows its state", async () => {
      const wrapper = mountPage([pivot()]);
      await settle();
      await openMenu(wrapper, "p2");
      expect(
        menuItem("Hide empty rows and columns")!.getAttribute("aria-checked")
      ).toBe("false");
      await click(menuItem("Hide empty rows and columns"));
      expect(lastPanels(wrapper)[0]).toMatchObject({ hideEmpty: true });

      await openMenu(wrapper, "p2");
      expect(
        menuItem("Hide empty rows and columns")!.getAttribute("aria-checked")
      ).toBe("true");
      await click(menuItem("Hide empty rows and columns"));
      expect(lastPanels(wrapper)[0]).not.toHaveProperty("hideEmpty");
    });

    it("shows and hides subtotals of a table with two row levels from its menu, and keeps the choice when a level goes and comes back", async () => {
      const wrapper = mountPage([
        pivot({ rows: [{ path: ["design"] }, { path: ["status"] }] }),
      ]);
      await settle();
      const subtotals = () =>
        wrapper
          .findAll('[data-panel-id="p2"] tbody th')
          .filter((th) => th.text() === "Total").length;
      const before = subtotals();
      expect(before).toBeGreaterThan(0);
      await openMenu(wrapper, "p2");
      await click(menuItem("Hide subtotals"));
      expect(lastPanels(wrapper)[0]).toMatchObject({ hideSubtotals: true });
      expect(subtotals()).toBe(0);

      await openMenu(wrapper, "p2");
      expect(menuItem("Hide subtotals")).toBeUndefined();
      menuItem("Show subtotals")!.dispatchEvent(
        new KeyboardEvent("keydown", { key: "Escape", bubbles: true })
      );
      await settle();
      await click(
        wrapper
          .findAll('[data-panel-id="p2"] thead button')
          .find((b) => b.text() === "Remove row level Status")!.element
      );
      expect(lastPanels(wrapper)[0]).toMatchObject({ hideSubtotals: true });
      await dropOn(wrapper, "Status", edge(wrapper, "p2", "rows"));
      expect(lastPanels(wrapper)[0]).toMatchObject({ hideSubtotals: true });
      expect(subtotals()).toBe(0);

      await openMenu(wrapper, "p2");
      await click(menuItem("Show subtotals"));
      expect(lastPanels(wrapper)[0]).not.toHaveProperty("hideSubtotals");
      expect(subtotals()).toBe(before);
    });

    it("shows the queries of the panel and their responses in one window, and closes it with Escape", async () => {
      const wrapper = mountPage([chart()]);
      await settle();
      await openMenu(wrapper, "p1");
      await click(menuItem("Show query"));
      const shown = document.querySelector("#dashboard-panel-query")!;
      expect(shown.getAttribute("role")).toBe("dialog");
      expect(shown.textContent).toContain("Query of Status");
      expect(shown.querySelectorAll("[data-query]").length).toBeGreaterThan(0);
      expect(shown.querySelector("[data-query]")!.textContent).toContain(
        "Collections_groupBy"
      );
      expect(shown.querySelectorAll("[data-response]").length).toBe(
        shown.querySelectorAll("[data-query]").length
      );
      window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
      await settle();
      expect(document.querySelector("#dashboard-panel-query")).toBeNull();
    });

    it("shows the queries of a count tile as well", async () => {
      const wrapper = mountPage([count()]);
      await settle();
      await openMenu(wrapper, "p3");
      await click(menuItem("Show query"));
      expect(
        document.querySelectorAll("#dashboard-panel-query [data-query]").length
      ).toBeGreaterThan(0);
    });

    it("removes the panel and puts focus on the menu of the panel that took its place, or on the root table when none is left", async () => {
      const wrapper = mountPage([
        chart({ id: "p1" }),
        chart({ id: "p2", dimension: { path: ["design"] } }),
      ]);
      await settle();
      await openMenu(wrapper, "p1");
      await click(menuItem("Remove panel"));
      await afterFocusReturn();
      expect(lastPanels(wrapper).map((panel) => panel.id)).toEqual(["p2"]);
      expect(document.activeElement).toBe(menuOf(wrapper, "p2").element);
      await openMenu(wrapper, "p2");
      await click(menuItem("Remove panel"));
      await afterFocusReturn();
      expect(lastPanels(wrapper)).toEqual([]);
      expect(document.activeElement).toBe(rootSelect(wrapper).element);
    });
  });

  describe("an older saved shape", () => {
    it("shows a chart that was stored in table view as a table", async () => {
      const { parsePanels } = await import(
        "../../../../app/utils/dashboard/panel"
      );
      const wrapper = mountPage(parsePanels([{ ...chart(), view: "table" }]));
      await settle();
      const box = wrapper.get('[data-panel-id="p1"]');
      expect(box.find("table").exists()).toBe(true);
      const item = await viewItem(wrapper, "p1");
      expect(item.textContent).toContain("Show as chart");
      expect(item.hasAttribute("aria-disabled")).toBe(false);
    });
  });
});

describe("resizing a panel by its corner handle", () => {
  const spec = {
    gridTemplateColumns: "300px 300px 300px",
    columnGap: "16px",
    gridAutoRows: "176px",
  };
  const pointer = (type: string, x: number, y: number) =>
    new MouseEvent(type, { clientX: x, clientY: y, bubbles: true });
  const handle = (wrapper: VueWrapper, id: string) =>
    wrapper.get(`[data-panel-id="${id}"] [data-resize-handle]`);
  const outline = (wrapper: VueWrapper, id: string) =>
    wrapper.find(`[data-panel-id="${id}"] [data-resize-outline]`);
  const panelEvents = (wrapper: VueWrapper) =>
    wrapper.emitted("update:modelValue") ?? [];

  beforeEach(() => {
    const real = window.getComputedStyle.bind(window);
    vi.spyOn(window, "getComputedStyle").mockImplementation(
      (element, ...rest) =>
        element instanceof HTMLElement && "panelGrid" in element.dataset
          ? ({ ...spec } as CSSStyleDeclaration)
          : real(element, ...rest)
    );
  });
  afterEach(() => vi.restoreAllMocks());

  const start = async (wrapper: VueWrapper) => {
    await handle(wrapper, "p1").element.dispatchEvent(
      pointer("pointerdown", 0, 0)
    );
    await settle();
  };
  const move = async (x: number, y: number) => {
    window.dispatchEvent(pointer("pointermove", x, y));
    await settle();
  };

  it("shows the snapped outline while dragging and commits one layout change on release", async () => {
    const wrapper = mountPage([
      chart({ view: "chart", layout: { height: 2, width: 1 } }),
    ]);
    await settle();
    const before = panelEvents(wrapper).length;
    expect(handle(wrapper, "p1").attributes("aria-hidden")).toBe("true");
    expect(handle(wrapper, "p1").attributes("role")).toBeUndefined();
    expect(handle(wrapper, "p1").attributes("aria-label")).toBeUndefined();
    expect(handle(wrapper, "p1").classes()).toEqual(
      expect.arrayContaining(["h-6", "w-6"])
    );
    await start(wrapper);
    await move(170, 300);
    const box = outline(wrapper, "p1").element as HTMLElement;
    expect([box.style.width, box.style.height]).toEqual(["616px", "752px"]);
    expect(panelEvents(wrapper)).toHaveLength(before);
    window.dispatchEvent(pointer("pointerup", 170, 300));
    await settle();
    expect(panelEvents(wrapper)).toHaveLength(before + 1);
    expect(lastPanels(wrapper)[0]!.layout).toEqual({
      height: 4,
      width: 2,
    });
    expect(outline(wrapper, "p1").exists()).toBe(false);
  });

  const edge = (wrapper: VueWrapper, side: "right" | "bottom") =>
    wrapper.get(`[data-panel-id="p1"] [data-resize-edge="${side}"]`);

  it.each([
    ["right", "ew-resize", ["616px", "368px"], { height: 2, width: 2 }],
    ["bottom", "ns-resize", ["300px", "752px"], { height: 4, width: 1 }],
  ] as const)(
    "the %s edge resizes one axis only, with the same outline and one change",
    async (side, cursor, size, layout) => {
      const wrapper = mountPage([
        chart({ view: "chart", layout: { height: 2, width: 1 } }),
      ]);
      await settle();
      const before = panelEvents(wrapper).length;
      const strip = edge(wrapper, side);
      expect(strip.classes()).toContain(`cursor-${cursor}`);
      expect(strip.attributes("aria-hidden")).toBe("true");
      strip.element.dispatchEvent(pointer("pointerdown", 0, 0));
      await settle();
      await move(170, 300);
      const box = outline(wrapper, "p1").element as HTMLElement;
      expect([box.style.width, box.style.height]).toEqual(size);
      expect(panelEvents(wrapper)).toHaveLength(before);
      window.dispatchEvent(pointer("pointerup", 170, 300));
      await settle();
      expect(panelEvents(wrapper)).toHaveLength(before + 1);
      expect(lastPanels(wrapper)[0]!.layout).toEqual(layout);
    }
  );

  it("keeps the edges narrow, inside the panel padding, and clear of the corner", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    expect(edge(wrapper, "right").classes()).toEqual(
      expect.arrayContaining(["w-2", "right-0", "bottom-6"])
    );
    expect(edge(wrapper, "bottom").classes()).toEqual(
      expect.arrayContaining(["h-2", "bottom-0", "right-6"])
    );
    expect(handle(wrapper, "p1").classes()).toContain("cursor-nwse-resize");
  });

  it("changes nothing when Escape is pressed during the drag, or when the drag snaps back", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    const before = panelEvents(wrapper).length;
    await start(wrapper);
    await move(400, 0);
    window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    await settle();
    expect(outline(wrapper, "p1").exists()).toBe(false);
    window.dispatchEvent(pointer("pointerup", 400, 0));
    await settle();
    await start(wrapper);
    await move(10, 10);
    window.dispatchEvent(pointer("pointerup", 10, 10));
    await settle();
    expect(panelEvents(wrapper)).toHaveLength(before);
  });
});

describe("the panel grid", () => {
  const box = (wrapper: VueWrapper, id: string) =>
    wrapper.find(`[data-panel-id="${id}"]`);
  const order = (wrapper: VueWrapper) =>
    wrapper
      .findAll("[data-panel-id]")
      .map((el) => el.attributes("data-panel-id"));
  const three = () => [
    chart({ id: "p1" }),
    chart({ id: "p2", dimension: { path: ["design"] } }),
    pivot({ id: "p3" }),
  ];
  const stateIds = (wrapper: VueWrapper) =>
    lastPanels(wrapper).map((panel) => panel.id);

  it("has 3 columns on a wide screen, 2 on a medium one and 1 on a narrow one, filled dense", async () => {
    const wrapper = mountPage([chart()]);
    await settle();
    expect(wrapper.find("[data-panel-grid]").classes()).toEqual(
      expect.arrayContaining([
        "grid",
        "grid-cols-1",
        "md:grid-cols-2",
        "lg:grid-cols-3",
        "grid-flow-dense",
      ])
    );
  });

  it("spans a panel by its width and height, and shrinks it to the columns there are", async () => {
    const layouts = [
      { height: 4, width: 1 },
      { height: 2, width: 1 },
      { height: 4, width: 2 },
      { height: 1, width: 3 },
    ] as const;
    const wrapper = mountPage(
      layouts.map((layout, i) => chart({ id: `p${i}`, layout }))
    );
    await settle();
    const spans = layouts.map((_, i) =>
      box(wrapper, `p${i}`)
        .classes()
        .filter((name) => name.includes("span"))
        .sort()
    );
    expect(spans).toEqual([
      ["row-span-4"],
      ["row-span-2"],
      ["md:col-span-2", "row-span-4"],
      ["lg:col-span-3", "md:col-span-2"],
    ]);
  });

  it("keeps the panels in the order of the state", async () => {
    const wrapper = mountPage(three());
    await settle();
    expect(order(wrapper)).toEqual(["p1", "p2", "p3"]);
  });

  const spec = {
    gridTemplateColumns: "300px 300px 300px",
    columnGap: "16px",
    gridAutoRows: "176px",
  };
  const slots: Record<string, [number, number, number, number]> = {
    p1: [0, 0, 300, 176],
    p2: [316, 0, 300, 176],
    p3: [632, 0, 300, 176],
  };
  const pointer = (type: string, x: number, y: number) =>
    new MouseEvent(type, { clientX: x, clientY: y, bubbles: true });
  const handle = (wrapper: VueWrapper, id: string) =>
    wrapper.get(`[data-panel-id="${id}"] [data-move-handle]`);
  const landing = (wrapper: VueWrapper) => wrapper.find("[data-drop-outline]");

  beforeEach(() => {
    const real = window.getComputedStyle.bind(window);
    vi.spyOn(window, "getComputedStyle").mockImplementation(
      (element, ...rest) =>
        element instanceof HTMLElement && "panelGrid" in element.dataset
          ? ({ ...spec } as CSSStyleDeclaration)
          : real(element, ...rest)
    );
    vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(
      function (this: Element) {
        const [left, top, width, height] =
          slots[this.getAttribute("data-panel-id") ?? ""] ??
          (this.hasAttribute("data-panel-grid")
            ? [0, 0, 932, 1700]
            : [0, 0, 0, 0]);
        return {
          left,
          top,
          width,
          height,
          right: left + width,
          bottom: top + height,
          x: left,
          y: top,
          toJSON: () => ({}),
        };
      }
    );
  });
  afterEach(() => vi.restoreAllMocks());

  const grab = async (wrapper: VueWrapper, id: string) => {
    handle(wrapper, id).element.dispatchEvent(pointer("pointerdown", 5, 5));
    await settle();
  };
  const move = async (x: number, y: number) => {
    window.dispatchEvent(pointer("pointermove", x, y));
    await settle();
  };
  const release = async (x: number, y: number) => {
    window.dispatchEvent(pointer("pointerup", x, y));
    await settle();
  };

  it("uses pointer events on the move handle, so it works by touch, and not native drag", async () => {
    const wrapper = mountPage(three());
    await settle();
    const move = handle(wrapper, "p1");
    expect(move.attributes("draggable")).toBeUndefined();
    expect(move.classes()).toContain("touch-none");
  });

  it("drops anywhere on the target panel, shows a dashed landing with the dragged size, dims the dragged panel, and commits one move", async () => {
    const wrapper = mountPage(three());
    await settle();
    const before = wrapper.emitted("update:modelValue")?.length ?? 0;
    await grab(wrapper, "p1");
    expect(box(wrapper, "p1").classes()).toContain("opacity-50");
    await move(700, 100);
    const outline = landing(wrapper).element as HTMLElement;
    expect(outline.getAttribute("aria-hidden")).toBe("true");
    expect(outline.style.width).toBe("300px");
    expect(outline.style.height).toBe("752px");
    expect(wrapper.emitted("update:modelValue")?.length ?? 0).toBe(before);
    await release(700, 100);
    expect(stateIds(wrapper)).toEqual(["p2", "p1", "p3"]);
    expect(wrapper.emitted("update:modelValue")?.length).toBe(before + 1);
    expect(landing(wrapper).exists()).toBe(false);
    expect(box(wrapper, "p1").classes()).not.toContain("opacity-50");
  });

  it("drops into the empty grid area at the end", async () => {
    const wrapper = mountPage(three());
    await settle();
    await grab(wrapper, "p1");
    await move(100, 1650);
    await release(100, 1650);
    expect(stateIds(wrapper)).toEqual(["p2", "p3", "p1"]);
  });

  const tallBeside = () => [
    chart({ id: "p4", layout: { height: 3, width: 1 } }),
    pivot({ id: "p1", layout: { height: 2, width: 2 } }),
    count({ id: "p3" }),
    count({ id: "p2", path: [] }),
    pivot({ id: "p5", layout: { height: 4, width: 3 } }),
  ];

  it("reaches the place before a tall panel from the 2-column panel at its right, and shows the true landing there", async () => {
    const wrapper = mountPage(tallBeside());
    await settle();
    await grab(wrapper, "p1");
    await move(150, 100);
    const outline = landing(wrapper).element as HTMLElement;
    expect([
      outline.style.left,
      outline.style.top,
      outline.style.width,
      outline.style.height,
    ]).toEqual(["0px", "0px", "616px", "368px"]);
    await release(150, 100);
    expect(stateIds(wrapper)).toEqual(["p1", "p4", "p3", "p2", "p5"]);
  });

  it("keeps the order, and shows the panel where it is, when released over its own cells", async () => {
    const wrapper = mountPage(tallBeside());
    await settle();
    const before = wrapper.emitted("update:modelValue")?.length ?? 0;
    await grab(wrapper, "p1");
    await move(700, 100);
    const outline = landing(wrapper).element as HTMLElement;
    expect([outline.style.left, outline.style.top]).toEqual(["316px", "0px"]);
    await release(700, 100);
    expect(wrapper.emitted("update:modelValue")?.length ?? 0).toBe(before);
  });

  it("cancels on Escape, on a drop outside the grid, and on a pointer cancel", async () => {
    const wrapper = mountPage(three());
    await settle();
    const before = wrapper.emitted("update:modelValue")?.length ?? 0;
    await grab(wrapper, "p1");
    await move(700, 100);
    window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    await settle();
    await release(700, 100);
    expect(landing(wrapper).exists()).toBe(false);
    await grab(wrapper, "p1");
    await move(2000, 100);
    await release(2000, 100);
    await grab(wrapper, "p1");
    await move(700, 100);
    window.dispatchEvent(pointer("pointercancel", 700, 100));
    await settle();
    expect(wrapper.emitted("update:modelValue")?.length ?? 0).toBe(before);
  });

  it("keeps the order when released over the dragged panel", async () => {
    const wrapper = mountPage(three());
    await settle();
    const before = wrapper.emitted("update:modelValue")?.length ?? 0;
    await grab(wrapper, "p2");
    await release(400, 50);
    expect(wrapper.emitted("update:modelValue")?.length ?? 0).toBe(before);
  });

  it("lets a panel that did not load be moved by its handle, and removed", async () => {
    const wrapper = mountPage([
      chart({ id: "p1" }),
      chart({ id: "p2", dimension: { path: ["status", "extra"] } }),
    ]);
    await settle();
    expect(box(wrapper, "p2").find("section").classes()).toContain("h-full");
    expect(box(wrapper, "p2").find("[data-move-handle]").exists()).toBe(true);
    await click(inPanel(wrapper, "p2", "Remove").element);
    expect(stateIds(wrapper)).toEqual(["p1"]);
  });
});

describe("count tiles", () => {
  const tile = (wrapper: VueWrapper, id: string) =>
    wrapper.get(`[data-panel-id="${id}"]`);

  it("adds a count tile on a reached table, or on the root table, from the fields list, 1 row and 1 column", async () => {
    const wrapper = mountPage([]);
    await settle();
    await addFromTree(wrapper, "Subpopulations");
    expect(lastPanels(wrapper)).toEqual([count({ id: "p1" })]);
    await addFromTree(wrapper, "Collections", 1);
    expect(lastPanels(wrapper).at(-1)).toEqual(count({ id: "p2", path: [] }));
  });

  it("counts the roots on the root and the distinct rows of a reached table, and links each to its table", async () => {
    const wrapper = mountPage([count({ id: "a", path: [] }), count()]);
    await settle();
    const [root, reached] = [tile(wrapper, "a"), tile(wrapper, "p3")];
    expect(root.get("a").text()).toContain("60");
    expect(root.get("a").attributes("href")).toBe("/demo/Collections");
    expect(reached.get("a").text()).toContain("90");
    expect(reached.get("a").attributes("href")).toBe(
      "/catalogue-demo/Subpopulations"
    );
  });

  it("follows a selection in a chart, and a tile on the root equals the filtered total", async () => {
    const wrapper = mountPage([chart(), count({ id: "a", path: [] }), count()]);
    await settle();
    await click(wrapper.get('g[data-group="Active"] path').element);
    const root = Number(/\d+/.exec(tile(wrapper, "a").get("a").text())![0]);
    const reached = Number(/\d+/.exec(tile(wrapper, "p3").get("a").text())![0]);
    expect(root).toBe(12);
    expect(reached).toBeGreaterThan(0);
    expect(reached).toBeLessThan(90);
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
  });

  it("makes no selection: no filter chip, and the other panels keep their totals", async () => {
    const wrapper = mountPage([chart({ selected: ["Active"] }), count()]);
    await settle();
    expect(chips(wrapper)).toEqual(["Status Active"]);
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
  });

  it("links a root tile to the explorer with the selection, and says all rows where the URL cannot hold it", async () => {
    const wrapper = mountPage([
      chart({ selected: ["Active", "Planned"] }),
      count({ id: "root", path: [] }),
      count({ id: "linked", path: ["subpopulations"] }),
    ]);
    await settle();
    const hrefOf = (id: string) => {
      const link = wrapper.get(`[data-panel-id="${id}"] a`);
      const url = new URL(link.attributes("href")!, "http://x");
      return [
        url.pathname,
        Object.fromEntries(url.searchParams),
        link.text(),
      ] as const;
    };
    const [path, params] = hrefOf("root");
    expect(path).toBe("/demo/Collections");
    expect(params).toEqual({ status: "Active|Planned" });
    expect(hrefOf("linked")[0]).toMatch(/\/Subpopulations$/);
    expect(hrefOf("linked")[1]).toEqual({});

    await wrapper.setProps({
      modelValue: {
        root: "Collections",
        panels: [chart({ selected: [null] }), count({ id: "root", path: [] })],
        dashboard: null,
      },
    });
    await settle();
    const [, noParams, text] = hrefOf("root");
    expect(noParams).toEqual({});
    expect(text).toContain("all rows");
  });

  it("says so when its table cannot be reached, and still offers Remove", async () => {
    const wrapper = mountPage([count({ path: ["nothing"] })]);
    await settle();
    expect(wrapper.text()).toContain("Column nothing cannot be found");
    await click(inPanel(wrapper, "p3", "Remove").element);
    expect(lastPanels(wrapper)).toEqual([]);
  });

  describe("count tiles while the root loads", () => {
    it("sends no query for a root tile before the paths are loaded, then asks within the cohort filter", async () => {
      let release!: (paths: IDimensionPath[]) => void;
      const held = new Promise<IDimensionPath[]>((resolve) => {
        release = resolve;
      });
      const sent: string[] = [];
      const wrapper = mountPage(
        [chart({ selected: ["Active"] }), count({ id: "a", path: [] })],
        {
          loadPaths: () => held,
          query: async (text) => {
            sent.push(text);
            return sampleQuery(text);
          },
        }
      );
      await settle();
      expect(sent).toEqual([]);
      expect(wrapper.find('[data-panel-id="a"] a').exists()).toBe(false);
      release(await loadSamplePaths("Collections"));
      await settle();
      expect(wrapper.get('[data-panel-id="a"] a').text()).toContain("12");
    });

    it("sends no query for a root tile when the paths fail to load", async () => {
      vi.spyOn(console, "error").mockImplementation(() => {});
      const sent: string[] = [];
      const wrapper = mountPage(
        [chart({ selected: ["Active"] }), count({ id: "a", path: [] })],
        {
          loadPaths: async () => {
            throw new Error("no metadata");
          },
          query: async (text) => {
            sent.push(text);
            return sampleQuery(text);
          },
        }
      );
      await settle();
      expect(sent).toEqual([]);
      expect(wrapper.find('[data-panel-id="a"] a').exists()).toBe(false);
    });
  });
});

describe("chart kind on a page", () => {
  const withOrder = async (root: string) =>
    (await loadSamplePaths(root)).map((entry) => ({
      ...entry,
      columns: entry.columns.map((column) =>
        column.id === "status" ? { ...column, hasOrder: true } : column
      ),
    }));

  it("opens a new chart on an ontology that carries order as bars, and on any other splitting column as a pie", async () => {
    const wrapper = mountPage([], { loadPaths: withOrder });
    await settle();
    await addFromTree(wrapper, "Status");
    await addFromTree(wrapper, "Design");
    expect(lastPanels(wrapper).map((panel) => panel.layout)).toEqual([
      { height: 2, width: 1 },
      { height: 2, width: 1 },
    ]);
  });

  it.each([
    [1, "min-h-[11rem]"],
    [2, "min-h-[23rem]"],
    [3, "min-h-[35rem]"],
    [4, "min-h-[47rem]"],
  ] as const)(
    "keeps a panel of height %i at least as tall as its grid rows, %s, whatever its content does",
    async (height, minimum) => {
      const wrapper = mountPage([pivot({ layout: { height, width: 2 } })]);
      await settle();
      const classes = wrapper.get('[data-panel-id="p2"]').classes();
      expect(classes).toContain(minimum);
      expect(classes).not.toContain("min-h-0");
    }
  );
});
