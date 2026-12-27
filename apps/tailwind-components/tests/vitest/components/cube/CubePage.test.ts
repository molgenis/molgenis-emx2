import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import CubePage from "../../../../app/components/cube/CubePage.vue";
import type { IDimensionPath } from "../../../../app/utils/cube/dimensionNodes";
import {
  loadSamplePaths,
  sampleQuery,
  SAMPLE_ROOTS,
} from "../../../../app/utils/cube/sampleCube";
import type { CubePageState, ICubePanel } from "../../../../types/cube";

type ChartPanel = Extract<ICubePanel, { kind: "chart" }>;
type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;

const chart = (over: Partial<ChartPanel> = {}): ChartPanel => ({
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "table",
  drill: [],
  order: "count",
  selected: [],
  ...over,
});

const pivot = (over: Partial<PivotPanel> = {}): PivotPanel => ({
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }],
  columns: { path: ["countries"] },
  order: "count",
  selected: { rows: [], columns: [] },
  ...over,
});

const mounted: VueWrapper[] = [];

function mountPage(
  initial: ICubePanel[],
  loaders: {
    loadPaths?: (root: string) => Promise<IDimensionPath[]>;
    query?: (text: string, signal: AbortSignal) => Promise<unknown>;
  } = {},
  root: string | null = "Collections",
  extra: Record<string, unknown> = {}
) {
  const wrapper: VueWrapper = mount(CubePage, {
    props: {
      modelValue: { root, panels: initial },
      "onUpdate:modelValue": (modelValue: CubePageState) =>
        wrapper.setProps({ modelValue }),
      query: loaders.query ?? sampleQuery,
      rootTables: SAMPLE_ROOTS,
      loadPaths: loaders.loadPaths ?? loadSamplePaths,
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

const lastState = (wrapper: VueWrapper) =>
  wrapper.emitted("update:modelValue")!.at(-1)![0] as CubePageState;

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
  return Number(/Total: (\d+)/.exec(section?.text() ?? "")?.[1]);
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

const radio = (label: string) =>
  [...dialog().querySelectorAll("label")]
    .find((entry) => entry.textContent?.trim() === label)
    ?.querySelector("input");

const chooseRoot = async (wrapper: VueWrapper, table: string) => {
  [
    ...wrapper.element.ownerDocument.querySelectorAll<HTMLElement>(
      "#listbox-cube-page-root-options li"
    ),
  ]
    .find((entry) => entry.textContent?.trim() === table)!
    .click();
  await settle();
};

const lastRoot = (wrapper: VueWrapper) => lastState(wrapper).root;

const pickDimension = async (label: string) => {
  await click(dialog().querySelector("#cube-panel-dimension"));
  await click(
    [
      ...dialog().querySelectorAll("#listbox-cube-panel-dimension-options li"),
    ].find((entry) => entry.querySelector("span")?.textContent === label)
  );
};

async function addPanel(
  wrapper: VueWrapper,
  kind: string,
  dimensions: string[]
) {
  await pageButton(wrapper, "Add panel").trigger("click");
  await settle();
  await click(radio(kind));
  for (const dimension of dimensions) await pickDimension(dimension);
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
        "Count of collections grouped by Subpopulations > Status"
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
      "Subpopulations › Countries › extra cannot be shown here"
    );
    expect(wrapper.text()).not.toContain("no longer in");
  });

  it("offers a pivot only Remove panel, so a dialog cannot cut its row levels", async () => {
    const wrapper = mountPage([
      pivot({
        rows: [{ path: ["design"] }, { path: ["status"] }],
        columns: { path: ["subpopulations", "countries", "extra"] },
      }),
    ]);
    await settle();
    expect(
      wrapper.findAll("button").map((button) => button.text())
    ).not.toContain("Change dimension");
    expect(wrapper.text()).toContain("Remove panel");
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
      wrapper.findAll("table button").find((b) => b.text() === "Active")!
        .element
    );
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(12);
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);

    await click(
      wrapper
        .findAll("button[aria-haspopup]")
        .find((b) => b.text() === "Cohort")!.element
    );
    await click(
      wrapper.findAll("button").find((b) => b.text() === "Select")!.element
    );
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(24);
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(12);
  });
});

describe("active filters", () => {
  it("shows one removable chip per selection, in one group for the root", async () => {
    const wrapper = mountPage([
      chart({ selected: ["Active", "Planned"] }),
      pivot({ selected: { rows: ["Longitudinal"], columns: [] } }),
    ]);
    await settle();
    const bar = wrapper.find("section[aria-label='Active filters']");
    expect(bar.findAll("h3").map((h) => h.text())).toEqual(["Collections"]);
    expect(bar.findAll("li").map((li) => li.text())).toEqual([
      "Status: Active , remove filter",
      "Status: Planned , remove filter",
      "Design: Longitudinal , remove filter",
    ]);
  });

  it("shows the label of a keyed group", async () => {
    const keyed = async (text: string) =>
      text.includes("{status:{name:ASC}}")
        ? {
            Collections_cube: [
              {
                _count: 5,
                status: { _key_code: "NL", name: "Netherlands" },
              },
            ],
          }
        : sampleQuery(text);
    const wrapper = mountPage([chart({ selected: ["NL"] })], { query: keyed });
    const chips = () =>
      wrapper.findAll("section[aria-label='Active filters'] li");
    await settle();
    expect(chips().map((li) => li.text())).toEqual([
      "Status: Netherlands , remove filter",
    ]);
  });

  it("shows the label of a keyed pivot row", async () => {
    const keyed = async (text: string) =>
      text.includes("{design:{name:ASC}}")
        ? {
            Collections_cube: [
              { _count: 5, design: { _key_code: "LG", name: "Longitudinal" } },
            ],
          }
        : sampleQuery(text);
    const wrapper = mountPage(
      [pivot({ selected: { rows: ["LG"], columns: [] } })],
      { query: keyed }
    );
    await settle();
    expect(
      wrapper
        .findAll("section[aria-label='Active filters'] li")
        .map((li) => li.text())
    ).toEqual(["Design: Longitudinal , remove filter"]);
  });

  it("clears the selection when its chip is removed, and only that one", async () => {
    const wrapper = mountPage([
      chart({ selected: ["Active", "Planned"] }),
      pivot(),
    ]);
    await settle();
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(20);

    await click(
      wrapper
        .findAll("section[aria-label='Active filters'] button")
        .find((b) => b.text().startsWith("Status: Active"))!.element
    );
    expect(lastPanels(wrapper)).toEqual([
      chart({ selected: ["Planned"] }),
      pivot(),
    ]);
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(8);

    await click(
      wrapper.find("section[aria-label='Active filters'] button").element
    );
    expect(lastPanels(wrapper)).toEqual([chart(), pivot()]);
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(60);
    expect(wrapper.find("section[aria-label='Active filters']").exists()).toBe(
      false
    );
  });
});

describe("changing and removing panels", () => {
  it("drops the panel's own selections when its dimension changes", async () => {
    const wrapper = mountPage([chart({ selected: ["Active"] }), pivot()]);
    await settle();
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(12);

    await pageButton(wrapper, "Change dimension").trigger("click");
    await settle();
    await pickDimension("Design");
    await click(inDialog("Change"));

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

  it("removes a panel", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await pageButton(wrapper, "Remove panel").trigger("click");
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
    await click(inPage(wrapper, "Change root table"));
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
    expect(dialog().querySelector("#cube-panel-dimension")).not.toBeNull();
  });
});

const inPage = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((button) => button.text() === label)?.element;

const panelCount = (wrapper: VueWrapper) =>
  wrapper.findAll("button").filter((b) => b.text() === "Remove panel").length;

const rootSelect = (wrapper: VueWrapper) =>
  wrapper.find<HTMLElement>("#cube-page-root");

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
        .findAll("#listbox-cube-page-root-options li")
        .map((entry) => entry.text())
    ).toEqual(SAMPLE_ROOTS.map((table) => table.label));
  });

  it("changes the root of an empty page at once, without asking", async () => {
    const wrapper = mountPage([]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    expect(lastState(wrapper)).toEqual({ root: "Subpopulations", panels: [] });
    expect(wrapper.find("#cube-root-change").exists()).toBe(false);
  });

  it("asks on the page before it changes the root while panels exist, and changes nothing yet", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    const ask = wrapper.find("#cube-root-change");
    expect(ask.attributes("role")).toBe("group");
    expect(
      wrapper.find(`#${ask.attributes("aria-labelledby")}`).text()
    ).toContain("Subpopulations");
    expect(ask.text()).toContain("2 panels");
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(panelCount(wrapper)).toBe(2);
  });

  it("moves focus into the question, and back to the select after either answer", async () => {
    const wrapper = mountPage([chart(), pivot()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    expect(document.activeElement).toBe(inPage(wrapper, "Change root table"));
    await click(inPage(wrapper, "Keep Collections"));
    expect(document.activeElement).toBe(rootSelect(wrapper).element);
    await chooseRoot(wrapper, "Subpopulations");
    await click(inPage(wrapper, "Change root table"));
    expect(document.activeElement).toBe(rootSelect(wrapper).element);
  });

  it("emits one new state with the new root and no panels when the user confirms", async () => {
    const wrapper = mountPage([chart({ selected: ["Active"] }), pivot()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await click(inPage(wrapper, "Change root table"));
    expect(wrapper.emitted("update:modelValue")).toHaveLength(1);
    expect(lastState(wrapper)).toEqual({ root: "Subpopulations", panels: [] });
    expect(wrapper.find("#cube-root-change").exists()).toBe(false);
    expect(wrapper.find("section[aria-label='Active filters']").exists()).toBe(
      false
    );
    expect(panelCount(wrapper)).toBe(0);
  });

  it("keeps the root and the panels when the user cancels", async () => {
    const wrapper = mountPage([chart({ selected: ["Active"] }), pivot()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await click(inPage(wrapper, "Keep Collections"));
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(wrapper.find("#cube-root-change").exists()).toBe(false);
    expect(rootSelect(wrapper).text()).toContain("Collections");
    expect(panelCount(wrapper)).toBe(2);
  });

  it("cancels the question when the user picks the current root again", async () => {
    const wrapper = mountPage([chart()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await chooseRoot(wrapper, "Collections");
    expect(wrapper.find("#cube-root-change").exists()).toBe(false);
  });

  it("drops the question when the panels go away or the root changes from outside", async () => {
    const wrapper = mountPage([chart()]);
    await settle();
    await chooseRoot(wrapper, "Subpopulations");
    await wrapper.setProps({ modelValue: { root: "Collections", panels: [] } });
    expect(wrapper.find("#cube-root-change").exists()).toBe(false);

    await wrapper.setProps({
      modelValue: { root: "Collections", panels: [chart()] },
    });
    await chooseRoot(wrapper, "Subpopulations");
    await wrapper.setProps({
      modelValue: { root: "Subpopulations", panels: [chart()] },
    });
    expect(wrapper.find("#cube-root-change").exists()).toBe(false);
  });

  it("forgets the group labels of the old root", async () => {
    const keyed = async (text: string) =>
      text.includes("Collections_cube") && text.includes("{status:{name:ASC}}")
        ? {
            Collections_cube: [
              { _count: 5, status: { _key_code: "NL", name: "Netherlands" } },
            ],
          }
        : sampleQuery(text);
    const wrapper = mountPage([chart({ selected: ["NL"] })], { query: keyed });
    await settle();
    const chips = () =>
      wrapper
        .findAll("section[aria-label='Active filters'] li")
        .map((li) => li.text());
    expect(chips()).toEqual(["Status: Netherlands , remove filter"]);
    await wrapper.setProps({
      modelValue: {
        root: "Subpopulations",
        panels: [chart({ selected: ["NL"] })],
      },
    });
    await settle();
    expect(chips()).toEqual(["Status: NL , remove filter"]);
  });

  it("names the filter group after the label of the root table", async () => {
    const wrapper = mountPage(
      [chart({ selected: ["Active"] })],
      {},
      "Collections",
      { rootTables: [{ id: "Collections", label: "Studies" }] }
    );
    await settle();
    expect(wrapper.find("section[aria-label='Active filters'] h3").text()).toBe(
      "Studies"
    );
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

describe("the pencil in a chart header", () => {
  it("is an icon button named Change dimension that opens the dimension change", async () => {
    const wrapper = mountPage([chart()]);
    await settle();
    const header = wrapper.find("section[aria-label^='Count of'] header");
    const pencil = header
      .findAll("button")
      .find((button) => button.text() === "Change dimension")!;
    expect(pencil.find("svg").exists()).toBe(true);
    expect(pencil.find("span.sr-only").text()).toBe("Change dimension");
    await click(pencil.element);
    expect(dialog().textContent).toContain("Change dimension");
    expect(inDialog("Change")).toBeDefined();
    expect(dialog().textContent).not.toContain("Panel type");
  });
});
