import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import DashboardPage from "../../../../app/components/dashboard/DashboardPage.vue";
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
  view: "table",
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
  extra: Record<string, unknown> = { loadFields: loadSampleFields }
) {
  const wrapper: VueWrapper = mount(DashboardPage, {
    props: {
      modelValue: { root: "Collections", panels, dashboard: null },
      "onUpdate:modelValue": (modelValue: DashboardState) =>
        wrapper.setProps({ modelValue }),
      query: sampleQuery,
      rootTables: SAMPLE_ROOTS,
      loadPaths: loadSamplePaths,
      tableLink: (tableId: string) => `/demo/${tableId}`,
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
  for (let i = 0; i < 5; i++) await flushPromises();
};

const panelsOf = (wrapper: VueWrapper) =>
  (wrapper.emitted("update:modelValue")!.at(-1)![0] as DashboardState).panels;

const rowOf = (wrapper: VueWrapper, label: string, level = 2) =>
  wrapper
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
  it("shows the sidebar to a page that can load fields, and none to a read-only page", async () => {
    const editable = mountPage([]);
    await settle();
    expect(editable.find('aside[aria-label="Fields"]').exists()).toBe(true);
    expect(rowOf(editable, "Status").exists()).toBe(true);
    const readOnly = mountPage([], {});
    await settle();
    expect(readOnly.find('aside[aria-label="Fields"]').exists()).toBe(false);
    expect(readOnly.find('[role="tree"]').exists()).toBe(false);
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

  it("takes no drop of a table on a chart's dimension or a drop with no field in hand", async () => {
    const wrapper = mountPage([chart]);
    await settle();
    await drag(
      rowOf(wrapper, "Subpopulations").element,
      within(wrapper, '[data-panel-id="p1"]')
    );
    expect(panelsOf(wrapper)).toMatchObject([
      { id: "p1", kind: "chart" },
      { id: "p2", kind: "count", path: ["subpopulations"] },
    ]);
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
    expect(wrapper.find('p[role="status"]').text()).toBe(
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
});
