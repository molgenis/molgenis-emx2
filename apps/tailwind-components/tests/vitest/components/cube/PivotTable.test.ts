import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import PivotTable from "../../../../app/components/cube/PivotTable.vue";
import type { IPivotColumn, IPivotRow } from "../../../../app/utils/cube/pivot";

const column = (
  key: string,
  over: Partial<IPivotColumn> = {}
): IPivotColumn => ({
  key,
  label: key,
  selectable: true,
  selected: false,
  zoom: false,
  ...over,
});

const row = (
  key: string,
  cells: (string | null)[],
  over: Partial<IPivotRow> = {}
): IPivotRow => ({
  key,
  label: key,
  depth: 0,
  selectable: true,
  selected: false,
  zoom: false,
  open: null,
  cells,
  total: null,
  ...over,
});

function mountTable(props: Record<string, unknown> = {}) {
  return mount(PivotTable, {
    props: {
      id: "t",
      caption: "Design by countries",
      rowHeader: "design",
      columns: [column("NL"), column("DE")],
      rows: [row("A", ["2 collections", null]), row("B", [null, null])],
      ...props,
    },
  });
}

const grid = (wrapper: ReturnType<typeof mountTable>) =>
  wrapper
    .findAll("tbody tr")
    .map((tr) => [
      tr.find("th button[aria-haspopup]").text(),
      ...tr.findAll("td").map((td) => td.text()),
    ]);

describe("horizontal overflow", () => {
  it("fits: a plain region with no fade, no tab stop and no hint", () => {
    const wrapper = mountTable();
    const region = wrapper.get('[role="region"]');
    expect(region.attributes("aria-label")).toBe("Design by countries");
    expect(region.attributes("tabindex")).toBeUndefined();
    expect(region.attributes("data-fade")).toBeUndefined();
    expect(wrapper.text()).not.toContain("Scroll sideways");
  });

  it("overflows: the region fades the hidden edge, takes focus and says it scrolls", async () => {
    const wrapper = mountTable();
    const region = wrapper.get('[role="region"]');
    Object.defineProperty(region.element, "scrollWidth", { value: 900 });
    Object.defineProperty(region.element, "clientWidth", { value: 300 });
    await region.trigger("scroll");
    expect(region.attributes("tabindex")).toBe("0");
    expect(region.attributes("data-fade")).toBe("right");
    expect(wrapper.text()).toContain("Scroll sideways for more columns");

    Object.defineProperty(region.element, "scrollLeft", { value: 600 });
    await region.trigger("scroll");
    expect(region.attributes("data-fade")).toBe("left");
  });
});

describe("cells", () => {
  it("shows the cell text and a dash for an empty cell", () => {
    expect(grid(mountTable())).toEqual([
      ["A", "2 collections", "–"],
      ["B", "–", "–"],
    ]);
  });

  it("hides the rows and columns that hold only dashes when asked", async () => {
    const wrapper = mountTable();
    await wrapper.find('input[type="checkbox"]').setValue(true);
    expect(grid(wrapper)).toEqual([["A", "2 collections"]]);
    expect(wrapper.findAll("thead th").map((th) => th.text())).toEqual([
      "design",
      "NL",
    ]);
  });
});

describe("row label menu", () => {
  it("opens with select for a row", async () => {
    const wrapper = mountTable();
    const label = wrapper.find("tbody th button[aria-haspopup]");
    expect(label.attributes("aria-expanded")).toBe("false");
    expect(label.attributes("aria-controls")).toBeUndefined();
    await label.trigger("click");
    expect(label.attributes("aria-expanded")).toBe("true");
    const items = wrapper.findAll(
      `#${label.attributes("aria-controls")} button`
    );
    expect(items.length).toBeGreaterThan(0);
    expect(items.map((item) => item.text())).toEqual(["Select"]);
    await items[0]!.trigger("click");
    expect(wrapper.emitted("selectRow")).toEqual([["A"]]);
  });

  it("opens a column menu with select only", async () => {
    const wrapper = mountTable();
    const trigger = wrapper.find("thead button");
    expect(trigger.attributes("aria-controls")).toBeUndefined();
    await trigger.trigger("click");
    expect(
      wrapper.find(`#${trigger.attributes("aria-controls")}`).exists()
    ).toBe(true);
    const items = wrapper.findAll("thead [id] button");
    expect(items.map((item) => item.text())).toEqual(["Select"]);
    await items[0]!.trigger("click");
    expect(wrapper.emitted("selectColumn")).toEqual([["NL"]]);
  });
});

describe("rest", () => {
  it("zooms into a rest row or column that offers it", async () => {
    const wrapper = mountTable({
      columns: [
        column("NL"),
        column("rest", { selectable: false, zoom: true }),
      ],
      rows: [
        row("rest", [null, null], {
          selectable: false,
          zoom: true,
        }),
      ],
    });
    await wrapper.find("thead button[data-zoom]").trigger("click");
    await wrapper.find("tbody button[data-zoom]").trigger("click");
    expect(wrapper.emitted("zoomColumn")).toEqual([["rest"]]);
    expect(wrapper.emitted("zoomRow")).toEqual([["rest"]]);
    expect(wrapper.find("tbody button[data-zoom]").text()).toContain("rest");
  });
});

describe("levels in the row header", () => {
  const pick = { pick: '<p data-pick="">the picker</p>' };
  const mountLevels = (levels: string[]) =>
    mount(PivotTable, {
      props: {
        id: "t",
        caption: "c",
        rowHeader: "collections",
        levels,
        columns: [column("NL")],
        rows: [row("A", [null])],
      },
      slots: pick,
    });

  it("lists each level with a remove button, once there is more than one", async () => {
    const wrapper = mountLevels(["design", "subpopulations > countries"]);
    const remove = wrapper
      .findAll("thead li button")
      .map((button) => button.text());
    expect(remove).toEqual([
      "Remove level design",
      "Remove level subpopulations > countries",
    ]);
    await wrapper.findAll("thead li button")[1]!.trigger("click");
    expect(wrapper.emitted("removeLevel")).toEqual([[1]]);
  });

  it("keeps the only level", () => {
    expect(mountLevels(["design"]).findAll("thead li button")).toEqual([]);
  });

  it("opens the pick slot from Add level and closes it on Escape", async () => {
    const wrapper = mountLevels(["design"]);
    expect(wrapper.find("[data-pick]").exists()).toBe(false);
    const add = wrapper.find("thead button[aria-haspopup]");
    expect(add.text()).toBe("Add level");
    await add.trigger("click");
    expect(add.attributes("aria-expanded")).toBe("true");
    expect(wrapper.find("[data-pick]").text()).toBe("the picker");
  });
});

describe("show and hide sub-rows", () => {
  it("names the toggle by the row and its state", () => {
    const wrapper = mountTable({
      rows: [
        row("A", [null, null], { open: true }),
        row("B", [null, null], { open: false }),
        row("C", [null, null]),
      ],
    });
    const toggles = wrapper
      .findAll("tbody tr")
      .map((tr) => tr.find("th button[aria-expanded]:not([aria-haspopup])"));
    expect(toggles.map((toggle) => toggle.exists() && toggle.text())).toEqual([
      "Collapse A",
      "Expand B",
      false,
    ]);
    expect(toggles[0]!.attributes("aria-expanded")).toBe("true");
    expect(toggles[1]!.attributes("aria-expanded")).toBe("false");
  });

  it("emits the toggle and indents a sub-row", async () => {
    const wrapper = mountTable({
      rows: [
        row("A", [null, null], { open: true }),
        row("A1", [null, null], { depth: 1 }),
      ],
    });
    await wrapper
      .find("tbody th button[aria-expanded]:not([aria-haspopup])")
      .trigger("click");
    expect(wrapper.emitted("toggleRow")).toEqual([["A"]]);
    const [top, sub] = wrapper.findAll("tbody th");
    expect(top!.attributes("style")).toContain("padding-left: 0.5rem");
    expect(sub!.attributes("style")).toContain("padding-left: 2rem");
  });

  it("a row that cannot be selected shows its hint in view and has no button", () => {
    const wrapper = mountTable({
      rows: [
        row("none", [null, null], {
          selectable: false,
          hint: "Cannot be selected",
        }),
      ],
      columns: [
        column("none", { selectable: false, hint: "Cannot be selected" }),
      ],
    });
    expect(wrapper.findAll("tbody button")).toEqual([]);
    expect(wrapper.find("tbody th").text()).toContain("Cannot be selected");
    expect(wrapper.find("thead th:nth-child(2)").text()).toContain(
      "Cannot be selected"
    );
  });
});
