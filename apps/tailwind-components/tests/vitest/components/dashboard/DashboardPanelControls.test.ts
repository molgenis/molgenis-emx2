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

describe("the view item", () => {
  const texts = () => menuItems().map((item) => item.textContent?.trim());

  it("is first in the menu, a separator after it: Show as table on a chart", async () => {
    const wrapper = mountControls(chart);
    await toggle(wrapper).trigger("click");
    const menu = document.querySelector('[role="menu"]')!;
    expect(menu.children[0]!.getAttribute("data-menu")).toBe("view-table");
    expect(menu.children[1]!.getAttribute("data-menu")).toBe("view-count");
    expect(menu.children[2]!.getAttribute("role")).toBe("separator");
    expect(texts().slice(0, 2)).toEqual(["Show as table", "Show as count"]);
    itemNamed("Show as table").click();
    expect(wrapper.emitted("view")).toEqual([["table"]]);
  });

  it("reads Show as chart on a table of one row level and asks for the chart", async () => {
    const wrapper = mountControls(table());
    await toggle(wrapper).trigger("click");
    const item = itemNamed("Show as chart");
    expect(item.hasAttribute("aria-disabled")).toBe(false);
    item.click();
    expect(wrapper.emitted("view")).toEqual([["chart"]]);
  });

  it.each([
    ["two row levels", table({ rows: [{ path: ["a"] }, { path: ["b"] }] })],
    ["a column", table({ columns: { path: ["countries"] } })],
    ["no fields", table({ rows: [] })],
  ])(
    "disables Show as chart when the table has %s, gives the reason, stays focusable and asks for nothing",
    async (_, panel) => {
      const wrapper = mountControls(panel);
      await toggle(wrapper).trigger("click");
      const item = document.querySelector<HTMLElement>(
        '[data-menu="view-chart"]'
      )!;
      expect(item.textContent).toContain("Show as chart");
      expect(item.getAttribute("aria-disabled")).toBe("true");
      expect(item.hasAttribute("disabled")).toBe(false);
      const reason = item.querySelector("[data-chart-reason]")!;
      expect(reason.textContent).toContain("Remove the other dimensions");
      expect(item.getAttribute("aria-describedby")).toBe(reason.id);
      item.click();
      expect(wrapper.emitted("view")).toBeUndefined();
      expect(document.querySelector('[role="menu"]')).not.toBeNull();
    }
  );

  it("offers the views that are not current, and asks for the one picked", async () => {
    const counted = { ...chart, view: "count" } as IDashboardPanel;
    const wrapper = mountControls(counted);
    await toggle(wrapper).trigger("click");
    expect(texts().slice(0, 2)).toEqual(["Show as chart", "Show as table"]);
    itemNamed("Show as table").click();
    expect(wrapper.emitted("view")).toEqual([["table"]]);
  });

  it("offers Show as count on a table, and asks for it", async () => {
    const wrapper = mountControls(table());
    await toggle(wrapper).trigger("click");
    expect(texts().slice(0, 2)).toEqual(["Show as chart", "Show as count"]);
    itemNamed("Show as count").click();
    expect(wrapper.emitted("view")).toEqual([["count"]]);
  });

  it("applies the same disabled rule to Show as chart from the count view of a table with two levels", async () => {
    const counted = table({
      rows: [{ path: ["a"] }, { path: ["b"] }],
      view: "count",
    });
    const wrapper = mountControls(counted);
    await toggle(wrapper).trigger("click");
    expect(texts().slice(0, 2)).toEqual([
      expect.stringContaining("Show as chart"),
      "Show as table",
    ]);
    const item = document.querySelector<HTMLElement>(
      '[data-menu="view-chart"]'
    )!;
    expect(item.getAttribute("aria-disabled")).toBe("true");
    item.click();
    expect(wrapper.emitted("view")).toBeUndefined();
  });

  it("drops the subtotals and hide-empty items in the count view", async () => {
    const wrapper = mountControls(
      table({ rows: [{ path: ["a"] }, { path: ["b"] }], view: "count" })
    );
    await toggle(wrapper).trigger("click");
    expect(menuItems().map((item) => item.getAttribute("data-menu"))).toEqual([
      "view-chart",
      "view-table",
      "hide-none",
      "show-query",
      "remove",
    ]);
  });

  it("has no view item on a count tile, and no menu on a panel that did not load", () => {
    const wrapper = mountControls(chart, false);
    expect(wrapper.find("[data-panel-menu]").exists()).toBe(false);
    expect(wrapper.find("[data-view-switch]").exists()).toBe(false);
  });

  it("has no view item on a count tile", async () => {
    const wrapper = mountControls(count);
    await toggle(wrapper).trigger("click");
    expect(texts().some((text) => /^Show as/.test(text ?? ""))).toBe(false);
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
  it("is a named menu button with the vertical-dots icon that says it has a popup and whether it is open", async () => {
    const wrapper = mountControls(chart);
    const button = toggle(wrapper);
    expect(button.attributes("aria-label")).toBe("Panel options for Status");
    expect(button.attributes("aria-haspopup")).toBe("menu");
    expect(button.attributes("aria-expanded")).toBe("false");
    await button.trigger("click");
    expect(button.attributes("aria-expanded")).toBe("true");
    expect(document.querySelector('[role="menu"]')).not.toBeNull();
  });

  it("holds the view item, Show query and Remove panel on a chart", async () => {
    const wrapper = mountControls(chart);
    await toggle(wrapper).trigger("click");
    expect(menuItems().map((item) => item.textContent?.trim())).toEqual([
      "Show as table",
      "Show as count",
      "Hide <empty>",
      "Show query",
      "Remove panel",
    ]);
  });

  it("holds the hide-empty choice on a table of one row level", async () => {
    const wrapper = mountControls(table());
    await toggle(wrapper).trigger("click");
    expect(menuItems().map((item) => item.textContent?.trim())).toEqual([
      "Show as chart",
      "Show as count",
      "Hide empty rows and columns",
      "Hide <empty>",
      "Show query",
      "Remove panel",
    ]);
  });

  it("orders the items view, subtotals, hide-empty, query, remove on a table of two row levels", async () => {
    const wrapper = mountControls(
      table({ rows: [{ path: ["a"] }, { path: ["b"] }] })
    );
    await toggle(wrapper).trigger("click");
    expect(menuItems().map((item) => item.getAttribute("data-menu"))).toEqual([
      "view-chart",
      "view-count",
      "subtotals",
      "hide-empty",
      "hide-none",
      "show-query",
      "remove",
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

  it("offers Hide subtotals as a plain menu item on a table with two or more row levels, and asks to hide them", async () => {
    const wrapper = mountControls(
      table({ rows: [{ path: ["a"] }, { path: ["b"] }] })
    );
    await toggle(wrapper).trigger("click");
    const item = itemNamed("Hide subtotals");
    expect(item.getAttribute("role")).toBe("menuitem");
    expect(item.hasAttribute("aria-checked")).toBe(false);
    item.click();
    expect(wrapper.emitted("subtotals")).toEqual([[false]]);
  });

  it("reads Show subtotals when they are hidden, and asks to show them", async () => {
    const wrapper = mountControls(
      table({ rows: [{ path: ["a"] }, { path: ["b"] }], hideSubtotals: true })
    );
    await toggle(wrapper).trigger("click");
    expect(
      menuItems().some((i) => i.textContent?.trim() === "Hide subtotals")
    ).toBe(false);
    itemNamed("Show subtotals").click();
    expect(wrapper.emitted("subtotals")).toEqual([[true]]);
  });

  it.each([
    ["a table of one row level", table()],
    ["a chart", chart],
  ])("has no Show subtotals on %s", async (_, panel) => {
    const wrapper = mountControls(panel);
    await toggle(wrapper).trigger("click");
    expect(
      menuItems().some((item) => item.textContent?.trim() === "Show subtotals")
    ).toBe(false);
  });

  it("offers Hide <empty> by default, as a plain item on a chart and a table, also in count view, and Show <empty> once hidden", async () => {
    for (const panel of [
      chart,
      table(),
      { ...chart, view: "count" } as IDashboardPanel,
    ]) {
      const wrapper = mountControls(panel);
      await toggle(wrapper).trigger("click");
      const item = itemNamed("Hide <empty>");
      expect(item.getAttribute("role")).toBe("menuitem");
      item.click();
      expect(wrapper.emitted("hideNone")).toEqual([[true]]);
      wrapper.unmount();
      document.body.innerHTML = "";
    }
    const hidden = mountControls({
      ...chart,
      hideNone: true,
    } as IDashboardPanel);
    await toggle(hidden).trigger("click");
    expect(
      menuItems().some((i) => i.textContent?.trim() === "Hide <empty>")
    ).toBe(false);
    itemNamed("Show <empty>").click();
    expect(hidden.emitted("hideNone")).toEqual([[false]]);
  });

  it("puts Hide <empty> after the hide-empty choice, and has none on a count tile", async () => {
    const wrapper = mountControls(table());
    await toggle(wrapper).trigger("click");
    expect(menuItems().map((item) => item.getAttribute("data-menu"))).toEqual([
      "view-chart",
      "view-count",
      "hide-empty",
      "hide-none",
      "show-query",
      "remove",
    ]);
    wrapper.unmount();
    document.body.innerHTML = "";
    const tile = mountControls(count);
    await toggle(tile).trigger("click");
    expect(menuItems().some((i) => /<empty>/.test(i.textContent ?? ""))).toBe(
      false
    );
  });
});
