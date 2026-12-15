import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import CubePage from "../../../../app/components/cube/CubePage.vue";
import type { IDimensionPath } from "../../../../app/utils/cube/dimensionNodes";
import {
  loadSamplePaths,
  sampleQuery,
  SAMPLE_ROOTS,
} from "../../../../app/utils/cube/sampleCube";
import type { ICubePanel } from "../../../../types/cube";

type ChartPanel = Extract<ICubePanel, { kind: "chart" }>;
type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;

const chart = (over: Partial<ChartPanel> = {}): ChartPanel => ({
  id: "p1",
  kind: "chart",
  dimension: { rootTableId: "Collections", path: ["status"] },
  view: "table",
  drill: [],
  order: "count",
  selected: [],
  ...over,
});

const pivot = (over: Partial<PivotPanel> = {}): PivotPanel => ({
  id: "p2",
  kind: "pivot",
  rows: [{ rootTableId: "Collections", path: ["design"] }],
  columns: { rootTableId: "Collections", path: ["countries"] },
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
  } = {}
) {
  const wrapper: VueWrapper = mount(CubePage, {
    props: {
      panels: initial,
      "onUpdate:panels": (panels: ICubePanel[]) => wrapper.setProps({ panels }),
      query: loaders.query ?? sampleQuery,
      rootTables: SAMPLE_ROOTS,
      loadPaths: loaders.loadPaths ?? loadSamplePaths,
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

const lastPanels = (wrapper: VueWrapper) =>
  wrapper.emitted("update:panels")!.at(-1)![0] as ICubePanel[];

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

const chooseRoot = async (table: string) => {
  [
    ...dialog().querySelectorAll<HTMLElement>(
      "#listbox-cube-panel-root-options li"
    ),
  ]
    .find((entry) => entry.textContent?.trim() === table)!
    .click();
  await settle();
};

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
  root: string,
  dimensions: string[]
) {
  await pageButton(wrapper, "Add panel").trigger("click");
  await settle();
  await click(radio(kind));
  await chooseRoot(root);
  for (const dimension of dimensions) await pickDimension(dimension);
  await click(inDialog("Add panel"));
}

describe("adding panels", () => {
  it("adds a chart and a pivot table on one root through the dialog", async () => {
    const wrapper = mountPage([]);
    await addPanel(wrapper, "Chart", "Collections", ["Status"]);
    await addPanel(wrapper, "Pivot table", "Collections", [
      "Design",
      "Countries",
    ]);
    expect(lastPanels(wrapper)).toEqual([chart({ view: "chart" }), pivot()]);
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
    expect(
      totalOf(wrapper, "Count of collections grouped by Design, Countries")
    ).toBe(60);
  });

  it("emits only the panels key, and keeps the zoom offset out of it", async () => {
    const wrapper = mountPage([chart({ view: "chart" })]);
    await settle();
    await click(wrapper.find('g[data-group="Other groups"] path').element);
    expect(wrapper.text()).toContain("Back");
    expect(componentEvents(wrapper)).toEqual([]);

    await click(wrapper.find('g[data-group="Lost"] path').element);
    expect(componentEvents(wrapper)).toEqual(["update:panels"]);
    expect(lastPanels(wrapper)).toEqual([
      chart({ view: "chart", selected: ["Lost"] }),
    ]);
  });

  it("shows a dimension that sits behind a ref when the URL holds one", async () => {
    const wrapper = mountPage([
      chart({
        dimension: {
          rootTableId: "Collections",
          path: ["subpopulations", "status"],
        },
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
        columns: {
          rootTableId: "Collections",
          path: ["subpopulations", "countries", "extra"],
        },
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
        rows: [
          { rootTableId: "Collections", path: ["design"] },
          { rootTableId: "Collections", path: ["status"] },
        ],
        columns: {
          rootTableId: "Collections",
          path: ["subpopulations", "countries", "extra"],
        },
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

  it("does not link panels on another root", async () => {
    const wrapper = mountPage([
      chart({ selected: ["Active"] }),
      chart({
        id: "p3",
        dimension: { rootTableId: "Subpopulations", path: ["status"] },
      }),
    ]);
    await settle();
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
    expect(totalOf(wrapper, "Count of subpopulations grouped by Status")).toBe(
      90
    );
  });
});

describe("active filters", () => {
  it("shows one removable chip per selection, grouped per root", async () => {
    const wrapper = mountPage([
      chart({ selected: ["Active", "Planned"] }),
      chart({
        id: "p3",
        dimension: { rootTableId: "Subpopulations", path: ["status"] },
        selected: ["Open"],
      }),
    ]);
    await settle();
    const bar = wrapper.find("section[aria-label='Active filters']");
    expect(bar.findAll("h3").map((h) => h.text())).toEqual([
      "Collections",
      "Subpopulations",
    ]);
    expect(bar.findAll("li").map((li) => li.text())).toEqual([
      "Status: Active , remove filter",
      "Status: Planned , remove filter",
      "Status: Open , remove filter",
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
        dimension: { rootTableId: "Collections", path: ["design"] },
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

describe("loading the paths of a root", () => {
  it("loads a root once, however often the dialog asks", async () => {
    const calls = { count: 0 };
    let release: () => void = () => {};
    const held = new Promise<void>((resolve) => (release = resolve));
    const wrapper = mountPage([chart(), pivot()], {
      loadPaths: async (root) => {
        calls.count++;
        await held;
        return loadSamplePaths(root);
      },
    });
    await pageButton(wrapper, "Add panel").trigger("click");
    await settle();
    await click(radio("Chart"));
    await chooseRoot("Collections");
    await chooseRoot("Subpopulations");
    await chooseRoot("Collections");
    release();
    await settle();
    expect(calls.count).toBe(2);
    expect(totalOf(wrapper, "Count of collections grouped by Status")).toBe(60);
  });

  it("shows the failure in the dialog and loads again on try again", async () => {
    let count = 0;
    const wrapper = mountPage([], {
      loadPaths: async (root) => {
        if (++count === 1) throw new Error("Table is busy");
        return loadSamplePaths(root);
      },
    });
    await pageButton(wrapper, "Add panel").trigger("click");
    await settle();
    await click(radio("Chart"));
    await chooseRoot("Collections");
    expect(dialog().querySelector("[role=alert]")?.textContent).toContain(
      "Table is busy"
    );
    await click(inDialog("Try again"));
    expect(count).toBe(2);
    expect(dialog().querySelector("[role=alert]")).toBeNull();
    expect(dialog().querySelector("#cube-panel-dimension")).not.toBeNull();
  });
});
