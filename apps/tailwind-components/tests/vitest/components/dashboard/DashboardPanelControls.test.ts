import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import DashboardPanelControls from "../../../../app/components/dashboard/DashboardPanelControls.vue";
import type { IDashboardPanel } from "../../../../types/dashboard";

const layout = { height: 4, width: 1 } as const;

const chart: IDashboardPanel = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  order: "count",
  selected: [],
  layout,
};

const table = (over: Record<string, unknown> = {}): IDashboardPanel =>
  ({
    id: "p2",
    kind: "pivot",
    rows: [{ path: ["design"] }],
    order: "count",
    selected: { rows: [], columns: [] },
    layout,
    ...over,
  } as IDashboardPanel);

const count: IDashboardPanel = {
  id: "p3",
  kind: "count",
  path: [],
  layout,
};

const mounted: VueWrapper[] = [];

function mountControls(panel: IDashboardPanel, ready = true) {
  const wrapper = mount(DashboardPanelControls, {
    props: { panel, title: "Status", ready },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  return wrapper;
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const viewButton = (wrapper: VueWrapper, view: "chart" | "table") =>
  wrapper.get<HTMLButtonElement>(`[data-view="${view}"]`);

const toggle = (wrapper: VueWrapper) => wrapper.get("[data-panel-menu]");

const menuItems = () => [
  ...document.querySelectorAll<HTMLElement>('[role="menu"] [role^="menuitem"]'),
];

const itemNamed = (name: string) =>
  menuItems().find((item) => item.textContent?.trim() === name)!;

const key = (target: Element, name: string) =>
  target.dispatchEvent(
    new KeyboardEvent("keydown", { key: name, bubbles: true })
  );

describe("the Chart and Table switch", () => {
  it("marks Chart pressed on a chart and Table pressed on a table, as a labelled group", () => {
    const onChart = mountControls(chart);
    expect(onChart.get('[role="group"]').attributes("aria-label")).toBe(
      "View of Status"
    );
    expect(viewButton(onChart, "chart").attributes("aria-pressed")).toBe(
      "true"
    );
    expect(viewButton(onChart, "table").attributes("aria-pressed")).toBe(
      "false"
    );

    const onTable = mountControls(table());
    expect(viewButton(onTable, "chart").attributes("aria-pressed")).toBe(
      "false"
    );
    expect(viewButton(onTable, "table").attributes("aria-pressed")).toBe(
      "true"
    );
  });

  it("asks for the other view when it is pressed", async () => {
    const onChart = mountControls(chart);
    await viewButton(onChart, "table").trigger("click");
    expect(onChart.emitted("view")).toEqual([["table"]]);

    const onTable = mountControls(table());
    await viewButton(onTable, "chart").trigger("click");
    expect(onTable.emitted("view")).toEqual([["chart"]]);
  });

  it.each([
    ["two row levels", table({ rows: [{ path: ["a"] }, { path: ["b"] }] })],
    ["a column", table({ columns: { path: ["countries"] } })],
    ["no fields", table({ rows: [] })],
  ])(
    "disables Chart with a reason when the table has %s, and stays focusable",
    async (_, panel) => {
      const wrapper = mountControls(panel);
      const chartButton = viewButton(wrapper, "chart");
      expect(chartButton.attributes("aria-disabled")).toBe("true");
      expect(chartButton.attributes("disabled")).toBeUndefined();
      const reason = wrapper.get("[data-chart-reason]");
      expect(reason.attributes("role")).toBe("tooltip");
      expect(chartButton.attributes("aria-describedby")).toBe(
        reason.attributes("id")
      );
      expect(reason.text()).toContain("Remove the other dimensions");
      await chartButton.trigger("click");
      expect(wrapper.emitted("view")).toBeUndefined();
    }
  );

  it("shows the reason on hover and on focus, and Escape hides it", async () => {
    const wrapper = mountControls(
      table({ rows: [{ path: ["a"] }, { path: ["b"] }] })
    );
    const reason = wrapper.get("[data-chart-reason]");
    expect(reason.classes()).toEqual(
      expect.arrayContaining(["group-hover:block", "group-focus-within:block"])
    );
    expect(reason.classes()).not.toContain("!hidden");
    await viewButton(wrapper, "chart").trigger("keydown", { key: "Escape" });
    expect(reason.classes()).toContain("!hidden");
    await viewButton(wrapper, "chart").trigger("focus");
    expect(reason.classes()).not.toContain("!hidden");
  });

  it("leaves Chart enabled, with no reason, on a table of one row level and no column", () => {
    const wrapper = mountControls(table());
    expect(
      viewButton(wrapper, "chart").attributes("aria-disabled")
    ).toBeUndefined();
    expect(wrapper.find("[data-chart-reason]").exists()).toBe(false);
  });

  it("has no switch on a count tile, and none on a panel that did not load", () => {
    expect(mountControls(count).find("[data-view-switch]").exists()).toBe(
      false
    );
    expect(
      mountControls(chart, false).find("[data-view-switch]").exists()
    ).toBe(false);
  });
});

describe("the move handle", () => {
  it("reports the pointer event, also on a panel that did not load, which has no menu", async () => {
    const wrapper = mountControls(chart, false);
    expect(wrapper.find("[data-panel-menu]").exists()).toBe(false);
    await wrapper.get("[data-move-handle]").trigger("pointerdown");
    expect(wrapper.emitted("move")).toHaveLength(1);
  });
});

describe("the panel menu", () => {
  it("is a named menu button that says it has a popup and whether it is open", async () => {
    const wrapper = mountControls(chart);
    const button = toggle(wrapper);
    expect(button.attributes("aria-label")).toBe("Panel options for Status");
    expect(button.attributes("aria-haspopup")).toBe("menu");
    expect(button.attributes("aria-expanded")).toBe("false");
    await button.trigger("click");
    expect(button.attributes("aria-expanded")).toBe("true");
    expect(document.querySelector('[role="menu"]')).not.toBeNull();
  });

  it("holds Show query and Remove panel on a chart", async () => {
    const wrapper = mountControls(chart);
    await toggle(wrapper).trigger("click");
    expect(menuItems().map((item) => item.textContent?.trim())).toEqual([
      "Show query",
      "Remove panel",
    ]);
  });

  it("holds the hide-empty choice first on a table", async () => {
    const wrapper = mountControls(table());
    await toggle(wrapper).trigger("click");
    expect(menuItems().map((item) => item.textContent?.trim())).toEqual([
      "Hide empty rows and columns",
      "Show query",
      "Remove panel",
    ]);
  });

  it("holds Show query and Remove panel on a count tile", async () => {
    const wrapper = mountControls(count);
    await toggle(wrapper).trigger("click");
    expect(menuItems().map((item) => item.textContent?.trim())).toEqual([
      "Show query",
      "Remove panel",
    ]);
  });

  it("shows whether hide empty is on, and asks for the opposite", async () => {
    const off = mountControls(table());
    await toggle(off).trigger("click");
    expect(
      itemNamed("Hide empty rows and columns").getAttribute("aria-checked")
    ).toBe("false");
    itemNamed("Hide empty rows and columns").click();
    expect(off.emitted("hideEmpty")).toEqual([[true]]);

    const on = mountControls(table({ hideEmpty: true }));
    await toggle(on).trigger("click");
    expect(
      itemNamed("Hide empty rows and columns").getAttribute("aria-checked")
    ).toBe("true");
    itemNamed("Hide empty rows and columns").click();
    expect(on.emitted("hideEmpty")).toEqual([[false]]);
  });

  it("emits showQuery and remove, and closes after each", async () => {
    const wrapper = mountControls(chart);
    await toggle(wrapper).trigger("click");
    itemNamed("Show query").click();
    await flushPromises();
    expect(wrapper.emitted("showQuery")).toHaveLength(1);
    expect(document.querySelector('[role="menu"]')).toBeNull();

    await toggle(wrapper).trigger("click");
    itemNamed("Remove panel").click();
    expect(wrapper.emitted("remove")).toHaveLength(1);
  });

  it("opens with the first item focused, moves with the arrow keys, and Escape closes it and returns focus to the button", async () => {
    const wrapper = mountControls(table());
    const button = toggle(wrapper);
    await button.trigger("click");
    const items = menuItems();
    expect(document.activeElement).toBe(items[0]);
    key(items[0]!, "ArrowDown");
    expect(document.activeElement).toBe(items[1]);
    key(items[1]!, "ArrowUp");
    expect(document.activeElement).toBe(items[0]);
    key(items[0]!, "ArrowUp");
    expect(document.activeElement).toBe(items.at(-1));
    key(items.at(-1)!, "Escape");
    await flushPromises();
    expect(document.querySelector('[role="menu"]')).toBeNull();
    expect(document.activeElement).toBe(button.element);
  });

  it("closes on a press outside it", async () => {
    const wrapper = mountControls(chart);
    await toggle(wrapper).trigger("click");
    document.body.dispatchEvent(new Event("pointerdown", { bubbles: true }));
    await flushPromises();
    expect(document.querySelector('[role="menu"]')).toBeNull();
  });
});
