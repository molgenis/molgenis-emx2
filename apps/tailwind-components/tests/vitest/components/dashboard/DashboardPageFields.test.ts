import {
  DOMWrapper,
  flushPromises,
  mount,
  type VueWrapper,
} from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import DashboardPage from "../../../../app/components/dashboard/DashboardPage.vue";
import type { IColumn } from "../../../../../metadata-utils/src/types";
import {
  toDimensionPath,
  type IFieldNode,
} from "../../../../app/utils/dashboard/dimensionNodes";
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

const chart: IDashboardPanel = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["design"] },
  view: "chart",
  order: "count",
  selected: ["Cohort"],
  layout: { height: 4, width: 1 },
};

const pivot: IDashboardPanel = {
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }],
  columns: { path: ["countries"] },
  order: "count",
  selected: { rows: [], columns: [] },
  layout: { height: 4, width: 2 },
};

const mounted: VueWrapper[] = [];

function mountPage(
  panels: IDashboardPanel[],
  extra: Record<string, unknown> = {}
) {
  const wrapper: VueWrapper = mount(DashboardPage, {
    props: {
      modelValue: { root: "Collections", panels, dashboard: null },
      "onUpdate:modelValue": (modelValue: DashboardState) =>
        wrapper.setProps({ modelValue }),
      query: sampleQuery,
      rootTables: SAMPLE_ROOTS,
      loadPaths: loadSamplePaths,
      loadFields: loadSampleFields,
      tableLink: (tableId: string) => `/demo/${tableId}`,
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
  for (let i = 0; i < 5; i++) {
    await flushPromises();
    await new Promise((done) => setTimeout(done, 0));
  }
};

const panelsOf = (wrapper: VueWrapper) =>
  (wrapper.emitted("update:modelValue")!.at(-1)![0] as DashboardState).panels;

const rowOf = (wrapper: VueWrapper, label: string, level = 2) =>
  new DOMWrapper(document.body)
    .findAll('[role="treeitem"][data-field-key]')
    .find(
      (item) =>
        item.find('[id*="-label-"]').text() === label &&
        item.attributes("aria-level") === String(level)
    )!;

function fire(element: Element, type: string): Event {
  const event = new Event(type, { bubbles: true, cancelable: true });
  Object.defineProperty(event, "dataTransfer", {
    value: { setData: () => undefined, dropEffect: "", effectAllowed: "" },
  });
  element.dispatchEvent(event);
  return event;
}

async function drag(row: Element, target: Element): Promise<boolean> {
  fire(row, "dragstart");
  const over = fire(target, "dragover");
  await settle();
  fire(target, "drop");
  fire(row, "dragend");
  await settle();
  return over.defaultPrevented;
}

const within = (wrapper: VueWrapper, selector: string) =>
  wrapper.find(selector).element;

describe("DashboardPage fields sidebar", () => {
  it("offers an Add to dashboard button, which opens the field list of the root in a side dialogue, with no sidebar beside the panels", async () => {
    const wrapper = mountPage([]);
    await settle();
    expect(wrapper.find("aside").exists()).toBe(false);
    expect(wrapper.get("[data-fields-open]").text()).toContain(
      "Add to dashboard"
    );
    expect(
      document.querySelector('section[aria-label="Add to dashboard"]')
    ).not.toBeNull();
    expect(rowOf(wrapper, "Status").exists()).toBe(true);
  });

  it("adds a chart for a column dropped on the page, and a count tile for a table", async () => {
    const wrapper = mountPage([]);
    await settle();
    const zone = within(wrapper, "[data-drop-zone]");
    expect(await drag(rowOf(wrapper, "Status").element, zone)).toBe(true);
    expect(panelsOf(wrapper)).toMatchObject([
      { id: "p1", kind: "chart", dimension: { path: ["status"] } },
    ]);
    await drag(rowOf(wrapper, "Subpopulations").element, zone);
    expect(panelsOf(wrapper).at(-1)).toMatchObject({
      id: "p2",
      kind: "count",
      path: ["subpopulations"],
    });
  });

  it("replaces the dimension of a chart dropped on, and clears its selection", async () => {
    const wrapper = mountPage([chart]);
    await settle();
    await drag(
      rowOf(wrapper, "Status").element,
      within(wrapper, '[data-panel-id="p1"]')
    );
    expect(panelsOf(wrapper)).toMatchObject([
      { id: "p1", dimension: { path: ["status"] }, selected: [] },
    ]);
  });

  it("adds a row level on a pivot's row header and sets its column on a column header", async () => {
    const wrapper = mountPage([pivot]);
    await settle();
    const edge = (name: string) =>
      within(wrapper, `[data-panel-id="p2"] [data-drop-edge="${name}"]`);
    await drag(rowOf(wrapper, "Status").element, edge("columns"));
    expect(panelsOf(wrapper)[0]).toMatchObject({
      columns: { path: ["status"] },
    });
    await drag(rowOf(wrapper, "Countries").element, edge("rows"));
    expect(panelsOf(wrapper)[0]).toMatchObject({
      rows: [{ path: ["design"] }, { path: ["countries"] }],
    });
  });

  it("refuses a table dropped on a chart, and takes a drop with no field in hand for nothing", async () => {
    const wrapper = mountPage([chart]);
    await settle();
    await drag(
      rowOf(wrapper, "Subpopulations").element,
      within(wrapper, '[data-panel-id="p1"]')
    );
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    expect(
      wrapper.findAll("[role=status]").map((entry) => entry.text())
    ).toContain(
      "Subpopulations is a table, so it cannot group this panel. Drop it beside the panels for a count tile, or open it in the fields list and drag one of its fields."
    );
    const stray = fire(within(wrapper, "[data-drop-zone]"), "dragover");
    expect(stray.defaultPrevented).toBe(false);
  });

  it("adds through the Add menu without a pointer, and says so", async () => {
    const wrapper = mountPage([]);
    await settle();
    const status = rowOf(wrapper, "Status");
    status.element.dispatchEvent(
      new KeyboardEvent("keydown", { key: "Enter", bubbles: true })
    );
    await settle();
    const items = [
      ...document.querySelectorAll<HTMLElement>('[role="menuitem"]'),
    ];
    expect(items.map((item) => item.textContent?.trim())).toEqual([
      "Chart",
      "Pivot table",
    ]);
    items[1]!.click();
    await settle();
    expect(panelsOf(wrapper)).toMatchObject([
      { id: "p1", kind: "pivot", rows: [{ path: ["status"] }] },
    ]);
    expect(wrapper.findAll('p[role="status"]').at(-1)!.text()).toBe(
      "Added a pivot table of Status"
    );
  });

  it("resolves a field below the loaded depth, so its panel is not reported as missing", async () => {
    const countries = {
      id: "design",
      label: "Design",
      columnType: "ONTOLOGY",
    } as const;
    const events = {
      id: "events",
      label: "Events",
      columnType: "REF_ARRAY",
      refSchemaId: "demo",
      refTableId: "Events",
    } as const;
    const deep: IFieldNode = {
      kind: "column",
      dimension: toDimensionPath([events], countries),
    };
    const wrapper = mountPage([], {
      loadFields: async () => [deep],
    });
    await settle();
    rowOf(wrapper, "Design").element.dispatchEvent(
      new KeyboardEvent("keydown", { key: "Enter", bubbles: true })
    );
    await settle();
    document.querySelector<HTMLElement>('[role="menuitem"]')!.click();
    await settle();
    expect(panelsOf(wrapper)).toMatchObject([
      { kind: "chart", dimension: { path: ["events", "design"] } },
    ]);
    expect(wrapper.text()).not.toContain("cannot be found");
  });

  describe("a path deeper than the loaded three tables", () => {
    const table = (id: string): IColumn => ({
      id,
      label: id,
      columnType: "REF_ARRAY",
      refSchemaId: "demo",
      refTableId: id,
    });
    const chain = [table("events"), table("visits"), table("rooms")];
    const leaf: IColumn = {
      id: "design",
      label: "Design",
      columnType: "ONTOLOGY",
    };
    const asked: string[] = [];
    const deepFields = async (
      root: string,
      trail: IColumn[]
    ): Promise<IFieldNode[]> => {
      asked.push(trail.map((column) => column.id).join("/"));
      if (trail.length < 3) {
        const next = chain[trail.length]!;
        return [{ kind: "table", dimension: toDimensionPath(trail, next) }];
      }
      return [{ kind: "column", dimension: toDimensionPath(trail, leaf) }];
    };
    const deepChart = (path: string[]): IDashboardPanel => ({
      ...chart,
      dimension: { path },
    });

    it("resolves a stored path step by step through the field loader, so it survives a reload", async () => {
      asked.length = 0;
      const wrapper = mountPage(
        [deepChart(["events", "visits", "rooms", "design"])],
        {
          loadFields: deepFields,
        }
      );
      await settle();
      expect(wrapper.text()).not.toContain("cannot be found");
      expect(asked).toEqual(
        expect.arrayContaining([
          "",
          "events",
          "events/visits",
          "events/visits/rooms",
        ])
      );
    });

    it("still reports a stored path that no step finds, and does not ask again", async () => {
      asked.length = 0;
      const wrapper = mountPage([deepChart(["events", "nothing"])], {
        loadFields: deepFields,
      });
      await settle();
      expect(wrapper.text()).toContain("cannot be found");
      const once = asked.length;
      await settle();
      expect(asked).toHaveLength(once);
    });
  });
});
