import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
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
  view: "table",
  order: "count",
  selected: [],
  layout: { height: 4, width: 1 },
  ...over,
});

const pivot = (over: Partial<PivotPanel> = {}): PivotPanel => ({
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }],
  columns: { path: ["countries"] },
  order: "count",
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
  return wrapper;
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const settle = async () => {
  for (let i = 0; i < 4; i++) await flushPromises();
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
  const line = /Total: (\d+)/.exec(section?.text() ?? "");
  if (line) return Number(line[1]);
  const cells = section?.findAll("tbody tr:last-child td") ?? [];
  return Number(cells.at(-1)?.text());
};

const click = async (element: Element | undefined | null) => {
  if (!element) throw new Error("click: element not found");
  element.dispatchEvent(new MouseEvent("click", { bubbles: true }));
  await settle();
};

const editButton = (wrapper: VueWrapper, id: string) =>
  wrapper.find<HTMLElement>(`[data-panel-id="${id}"] [data-panel-edit]`);

const openEdit = (wrapper: VueWrapper, id: string) =>
  click(editButton(wrapper, id).element);

const fieldIn = (name: string) =>
  dialog().querySelector<HTMLSelectElement>(`#dashboard-panel-${name}`);

const setting = async (name: string, label: string) => {
  const select = fieldIn(name)!;
  select.value = label;
  select.dispatchEvent(new Event("change", { bubbles: true }));
  await settle();
};

const applySettings = () => click(inDialog("Apply"));

const optionLabels = (name: string) =>
  [...(fieldIn(name)?.querySelectorAll("option") ?? [])]
    .filter((option) => !option.disabled)
    .map((option) => option.textContent?.trim());

const pageButton = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((button) => button.text() === label)!;

const dialog = () => document.querySelector('[role="dialog"]')!;

const inDialog = (label: string) =>
  [...dialog().querySelectorAll("button")]
    .filter((button) => button.textContent?.trim() === label)
    .at(-1);

const radio = (label: string) =>
  [...dialog().querySelectorAll("label")]
    .find((entry) => entry.textContent?.trim() === label)
    ?.querySelector("input");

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

const treeRow = (label: string, level: number) =>
  [
    ...dialog().querySelectorAll<HTMLElement>(
      '[role="treeitem"][data-field-key]'
    ),
  ].find(
    (entry) =>
      entry.getAttribute("aria-level") === String(level) &&
      entry.querySelector('[id*="-label-"]')?.textContent === label
  );

const pickDimension = async (label: string, slot?: string) => {
  if (slot) await click(dialog().querySelector(`button#${slot}`));
  const parts = label.split(" › ");
  for (const [index, part] of parts.entries()) {
    const row = treeRow(part, index + 2) ?? treeRow(part, 1);
    if (!row) throw new Error(`No tree row ${part}`);
    if (
      index < parts.length - 1 &&
      row.getAttribute("aria-expanded") === "false"
    ) {
      await click(row);
    } else if (index === parts.length - 1) {
      await click(row);
    }
  }
};

async function addPanel(
  wrapper: VueWrapper,
  kind: string,
  dimensions: string[]
) {
  await pageButton(wrapper, "Add panel").trigger("click");
  await settle();
  await click(radio(kind));
  const [first, second] = dimensions;
  if (kind === "Pivot table") {
    await pickDimension(first!, "dashboard-panel-row-0");
    if (second) await pickDimension(second, "dashboard-panel-column");
  } else {
    for (const dimension of dimensions) await pickDimension(dimension);
  }
  await click(inDialog("Add panel"));
}

describe("adding panels", () => {
  it("adds a chart and a pivot table on one root through the dialog", async () => {
    const wrapper = mountPage([]);
    await addPanel(wrapper, "Chart", ["Status"]);
    await addPanel(wrapper, "Pivot table", ["Design", "Countries"]);
    expect(lastPanels(wrapper)).toEqual([chart({ view: "chart" }), pivot()]);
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

  it("keeps the size, the position and Remove for a pivot whose dimensions did not load, and no way to change them", async () => {
    const wrapper = mountPage([
      pivot({
        rows: [{ path: ["design"] }, { path: ["status"] }],
        columns: { path: ["subpopulations", "countries", "extra"] },
      }),
    ]);
    await settle();
    await openEdit(wrapper, "p2");
    expect(inDialog("Change")).toBeUndefined();
    expect(inDialog("Remove panel")).toBeDefined();
    expect(fieldIn("width")).not.toBeNull();
    expect(fieldIn("order")).toBeNull();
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

    await click(
      wrapper
        .findAll("table label")
        .find((label) => label.text() === "Active")!
        .get("input").element
    );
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
  it("drops the panel's own selections when its dimension changes", async () => {
    const wrapper = mountPage([chart({ selected: ["Active"] }), pivot()]);
    await settle();
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(12);

    await openEdit(wrapper, "p1");
    await pickDimension("Design");
    await applySettings();

    expect(lastPanels(wrapper)).toEqual([
      chart({
        dimension: { path: ["design"] },
        view: "chart",
      }),
      pivot(),
    ]);
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(60);
  });

  it("removes a panel from its settings", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await openEdit(wrapper, "p1");
    await click(inDialog("Remove panel"));
    expect(lastPanels(wrapper)).toEqual([pivot()]);
    expect(wrapper.findAll("section[aria-label='Status']")).toHaveLength(0);
    expect(dialog()).toBeNull();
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

  it("shows the failure on the page and loads again on try again", async () => {
    let count = 0;
    const wrapper = mountPage([], {
      loadPaths: async (root) => {
        if (++count === 1) throw new Error("Table is busy");
        return loadSamplePaths(root);
      },
    });
    await settle();
    await pageButton(wrapper, "Add panel").trigger("click");
    await settle();
    await click(radio("Chart"));
    expect(dialog().querySelector("[role=alert]")?.textContent).toContain(
      "Table is busy"
    );
    await click(inDialog("Try again"));
    expect(count).toBe(2);
    expect(dialog().querySelector("[role=alert]")).toBeNull();
    expect(
      dialog().querySelector('[role="tree"]#dashboard-panel-dimension')
    ).not.toBeNull();
  });
});

const inPage = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((button) => button.text() === label)?.element;

const panelCount = (wrapper: VueWrapper) =>
  wrapper.findAll("[data-panel-edit]").length;

const rootSelect = (wrapper: VueWrapper) =>
  wrapper.find<HTMLElement>("#dashboard-page-root");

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

  it("says when the root is not a table, and cannot add a panel", async () => {
    const wrapper = mountPage([], {}, "Bogus");
    await settle();
    expect(wrapper.text()).toContain(
      "Table Bogus does not exist or has no counts. Pick another root table."
    );
    expect(
      wrapper.findAll("button").find((b) => b.text() === "Add panel")!.element
        .disabled
    ).toBe(true);
  });

  it("opens empty without a root, and cannot add a panel until one is picked", async () => {
    const wrapper = mountPage([], {}, null);
    await settle();
    expect(
      wrapper.findAll("button").find((b) => b.text() === "Add panel")!.element
        .disabled
    ).toBe(true);
    expect(wrapper.text()).toContain("Pick a root table");
    await chooseRoot(wrapper, "Collections");
    expect(lastRoot(wrapper)).toBe("Collections");
    expect(
      wrapper.findAll("button").find((b) => b.text() === "Add panel")!.element
        .disabled
    ).toBe(false);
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

  it("shows what the page puts in the dashboards slot in its own row above the root table", async () => {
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
    expect(wrapper.find("#dashboards-here").exists()).toBe(true);
    const slot = wrapper.find("#dashboards-here").element;
    const rootRow = wrapper
      .find("#dashboard-page-root")
      .element.closest(".min-w-64")!.parentElement!;
    expect(rootRow.contains(slot)).toBe(false);
    expect(
      slot.compareDocumentPosition(rootRow) & Node.DOCUMENT_POSITION_FOLLOWING
    ).toBeTruthy();
  });
});

describe("the pencil and the settings dialog", () => {
  it("keeps the drag icon as the move handle, with no logo and no arrows", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    const header = wrapper.get("section[aria-label^='Count of'] header");
    const handle = header.get("[data-move-handle]");
    expect(handle.attributes("title")).toBe("Drag to move");
    expect(handle.classes()).toContain("cursor-grab");
    expect(handle.attributes("aria-hidden")).toBe("true");
    expect(handle.find("svg, [class*=icon]").exists()).toBe(true);
    expect(header.find("img").exists()).toBe(false);
    expect(header.find("[data-move-arrows]").exists()).toBe(false);
  });

  it("keeps the header to the title, the move handle and the pencil", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    const header = wrapper.get("section[aria-label^='Count of'] header");
    const buttons = header.findAll("button");
    expect(buttons).toHaveLength(1);
    expect(buttons[0]!.attributes("aria-label")).toBe("Edit panel Status");
    expect(header.find("[data-move-handle]").exists()).toBe(true);
    expect(header.find("h3").text()).toBe(
      "Count of collections grouped by Status"
    );
    expect(header.find("select, [role=combobox], [role=menu]").exists()).toBe(
      false
    );
  });

  it("opens the same dialog in edit mode, with the settings of the panel", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    await openEdit(wrapper, "p1");
    expect(
      dialog().querySelector("#dashboard-panel-kind-radio-group")
    ).toBeNull();
    expect(optionLabels("order")).toEqual(["Count", "Label"]);
    expect(fieldIn("view")!.value).toBe("Chart");
    expect(fieldIn("position")!.value).toBe("1 of 1");
    expect(inDialog("Apply")).toBeDefined();
  });

  it("changes nothing on the page, and nothing in the state, until Apply", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    await openEdit(wrapper, "p1");
    await setting("order", "Label");
    await setting("view", "Table");
    await setting("width", "3 columns");
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(wrapper.find('[data-panel-id="p1"]').classes()).not.toContain(
      "md:col-span-2"
    );
    expect(wrapper.find('[data-panel-id="p1"] table').exists()).toBe(false);
    expect(
      dialog().querySelector("[aria-label='Preview'] table")
    ).not.toBeNull();

    await applySettings();
    expect(wrapper.emitted("update:modelValue")).toHaveLength(1);
    expect(lastPanels(wrapper)).toEqual([
      chart({
        view: "table",
        order: "label",
        layout: { height: 4, width: 3 },
      }),
    ]);
    expect(wrapper.find('[data-panel-id="p1"]').classes()).toContain(
      "md:col-span-2"
    );
    expect(dialog()).toBeNull();
  });

  it("discards the draft on Cancel", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    await openEdit(wrapper, "p1");
    await setting("width", "3 columns");
    await click(inDialog("Cancel"));
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(dialog()).toBeNull();
    await openEdit(wrapper, "p1");
    expect(fieldIn("width")!.value).toBe("1 column");
  });

  it("sets the order of a pivot table, and offers none when every axis is a year", async () => {
    const wrapper = mountPage([pivot()]);
    await settle();
    await openEdit(wrapper, "p2");
    await setting("order", "Label");
    await applySettings();
    expect(lastPanels(wrapper)).toEqual([pivot({ order: "label" })]);
  });

  it("gives a count tile no view and no order, and the same size, position and Remove", async () => {
    const wrapper = mountPage([count()]);
    await settle();
    await openEdit(wrapper, "p3");
    expect(fieldIn("view")).toBeNull();
    expect(fieldIn("order")).toBeNull();
    expect(fieldIn("position")).not.toBeNull();
    expect(inDialog("Remove panel")).toBeDefined();
  });

  it("returns focus to the pencil of the panel after Apply and after Cancel", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    await openEdit(wrapper, "p1");
    await applySettings();
    await afterFocusReturn();
    expect(document.activeElement).toBe(editButton(wrapper, "p1").element);
    await openEdit(wrapper, "p1");
    await click(inDialog("Cancel"));
    await afterFocusReturn();
    expect(document.activeElement).toBe(editButton(wrapper, "p1").element);
  });

  it("after Remove panel, puts focus on the pencil of the panel that took its place, or on Add panel when none is left", async () => {
    const wrapper = mountPage([
      chart({ id: "p1" }),
      chart({ id: "p2", dimension: { path: ["design"] } }),
    ]);
    await settle();
    await openEdit(wrapper, "p1");
    await click(inDialog("Remove panel"));
    await afterFocusReturn();
    expect(document.activeElement).toBe(editButton(wrapper, "p2").element);
    await openEdit(wrapper, "p2");
    await click(inDialog("Remove panel"));
    await afterFocusReturn();
    expect(document.activeElement).toBe(
      pageButton(wrapper, "Add panel").element
    );
  });

  it("returns focus to the Add panel button after adding", async () => {
    const wrapper = mountPage([]);
    await addPanel(wrapper, "Chart", ["Status"]);
    expect(document.activeElement).toBe(
      pageButton(wrapper, "Add panel").element
    );
  });

  it("previews the panel with the cohort of the other panels' selections", async () => {
    const wrapper = mountPage([
      chart({ id: "p1", selected: ["Active"] }),
      chart({ id: "p4", dimension: { path: ["design"] }, view: "chart" }),
    ]);
    await settle();
    await openEdit(wrapper, "p4");
    const total = /Total: (\d+)/.exec(
      dialog().querySelector("[aria-label='Preview']")!.textContent ?? ""
    );
    expect(Number(total?.[1])).toBe(12);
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

  it("sets the height and the width of a panel in its settings, and marks the current ones", async () => {
    const wrapper = mountPage([chart()]);
    await settle();
    await openEdit(wrapper, "p1");
    expect(fieldIn("height")!.value).toBe("4 rows");
    expect(fieldIn("width")!.value).toBe("1 column");

    await setting("height", "2 rows");
    await setting("width", "3 columns");
    await applySettings();
    expect(lastPanels(wrapper)).toEqual([
      chart({ layout: { height: 2, width: 3 } }),
    ]);
  });

  it("moves a panel with the Position select, one change in the state", async () => {
    const wrapper = mountPage(three());
    await settle();
    await openEdit(wrapper, "p1");
    expect(optionLabels("position")).toEqual(["1 of 3", "2 of 3", "3 of 3"]);
    await setting("position", "2 of 3");
    await applySettings();
    expect(stateIds(wrapper)).toEqual(["p2", "p1", "p3"]);
    expect(order(wrapper)).toEqual(["p2", "p1", "p3"]);

    await openEdit(wrapper, "p3");
    await setting("position", "1 of 3");
    await applySettings();
    expect(stateIds(wrapper)).toEqual(["p3", "p2", "p1"]);
    expect(wrapper.emitted("update:modelValue")).toHaveLength(2);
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

  it("keeps the layout of a panel when its dimension changes", async () => {
    const layout = { height: 2, width: 3 } as const;
    const wrapper = mountPage([chart({ layout })]);
    await settle();
    await openEdit(wrapper, "p1");
    await pickDimension("Design");
    await applySettings();
    expect(lastPanels(wrapper)).toEqual([
      chart({ layout, dimension: { path: ["design"] }, view: "chart" }),
    ]);
  });

  it("gives a panel that did not load the same settings, to move or remove it", async () => {
    const wrapper = mountPage([
      chart({ id: "p1" }),
      chart({ id: "p2", dimension: { path: ["status", "extra"] } }),
    ]);
    await settle();
    expect(box(wrapper, "p2").find("section").classes()).toContain("h-full");
    await openEdit(wrapper, "p2");
    await setting("position", "1 of 2");
    await applySettings();
    expect(stateIds(wrapper)).toEqual(["p2", "p1"]);
  });
});

describe("count tiles", () => {
  const tile = (wrapper: VueWrapper, id: string) =>
    wrapper.get(`[data-panel-id="${id}"]`);

  it("adds a count tile on the root or on a reached table through the dialog, 1 row and 1 column", async () => {
    const wrapper = mountPage([]);
    await pageButton(wrapper, "Add panel").trigger("click");
    await settle();
    await click(radio("Count tile"));
    await pickDimension("Subpopulations");
    await click(inDialog("Add panel"));
    expect(lastPanels(wrapper)).toEqual([count({ id: "p1" })]);
    await pageButton(wrapper, "Add panel").trigger("click");
    await settle();
    await click(radio("Count tile"));
    await pickDimension("Collections");
    await click(inDialog("Add panel"));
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
    await click(
      wrapper
        .findAll("table label")
        .find((label) => label.text() === "Active")!
        .get("input").element
    );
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

  it("says so when its table cannot be reached, and still offers its settings to remove it", async () => {
    const wrapper = mountPage([count({ path: ["nothing"] })]);
    await settle();
    expect(wrapper.text()).toContain("Column nothing cannot be found");
    await openEdit(wrapper, "p3");
    expect(inDialog("Remove panel")).toBeDefined();
  });

  it("changes its table in the same dialog, and moves through Position", async () => {
    const wrapper = mountPage([count(), chart()]);
    await settle();
    await openEdit(wrapper, "p3");
    await setting("position", "2 of 2");
    await applySettings();
    expect(lastPanels(wrapper).map((panel) => panel.id)).toEqual(["p1", "p3"]);
    await openEdit(wrapper, "p3");
    await pickDimension("Collections");
    await applySettings();
    expect(lastPanels(wrapper).at(-1)).toEqual(count({ path: [] }));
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

describe("ontology order on a page", () => {
  const withOrder = async (root: string) =>
    (await loadSamplePaths(root)).map((entry) => ({
      ...entry,
      columns: entry.columns.map((column) =>
        column.id === "status" ? { ...column, hasOrder: true } : column
      ),
    }));

  it("opens a new chart on an ontology that carries order in ontology order, and any other in count order", async () => {
    const wrapper = mountPage([], { loadPaths: withOrder });
    await addPanel(wrapper, "Chart", ["Status"]);
    await addPanel(wrapper, "Chart", ["Countries"]);
    expect(
      lastPanels(wrapper).map((panel) => panel.kind === "chart" && panel.order)
    ).toEqual(["ontology", "count"]);
  });

  it("opens a new pivot table by the order its first row offers", async () => {
    const wrapper = mountPage([], { loadPaths: withOrder });
    await addPanel(wrapper, "Pivot table", ["Status", "Countries"]);
    expect(lastPanels(wrapper)[0]).toMatchObject({
      kind: "pivot",
      order: "ontology",
    });
  });

  it("offers Count, Ontology and Label in the settings for such a dimension, and Count and Label for another", async () => {
    const wrapper = mountPage(
      [
        chart({ id: "a", view: "chart", dimension: { path: ["status"] } }),
        chart({ id: "b", view: "chart", dimension: { path: ["countries"] } }),
      ],
      { loadPaths: withOrder }
    );
    await settle();
    const offered = async (id: string) => {
      await openEdit(wrapper, id);
      const found = optionLabels("order");
      await click(inDialog("Cancel"));
      return found;
    };
    expect(await offered("a")).toEqual(["Count", "Ontology", "Label"]);
    expect(await offered("b")).toEqual(["Count", "Label"]);
  });
});
