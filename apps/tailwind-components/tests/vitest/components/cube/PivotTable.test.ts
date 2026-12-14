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
  canExpand: true,
  expanded: false,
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

  it("keeps a control row and still hides the empty columns when asked", async () => {
    const wrapper = mountTable({
      rows: [
        row("A", ["2 collections", null]),
        row("more", [], {
          control: "more",
          label: "Show more",
          selectable: false,
          canExpand: false,
        }),
      ],
    });
    await wrapper.find('input[type="checkbox"]').setValue(true);
    expect(wrapper.findAll("thead th").map((th) => th.text())).toEqual([
      "design",
      "NL",
    ]);
    expect(wrapper.findAll("tbody th").map((th) => th.text())).toContain(
      "Show more"
    );
  });
});

describe("row label menu", () => {
  it("opens with select, and pick a dimension for a row only", async () => {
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
    expect(items.map((item) => item.text())).toEqual([
      "Select",
      "Pick a dimension",
    ]);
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

  it("shows the pick slot after pick a dimension", async () => {
    const wrapper = mount(PivotTable, {
      props: {
        id: "t",
        caption: "c",
        rowHeader: "design",
        columns: [column("NL")],
        rows: [row("A", [null])],
      },
      slots: { pick: '<p data-pick="">the tree</p>' },
    });
    await wrapper.find("tbody th button[aria-haspopup]").trigger("click");
    expect(wrapper.find("[data-pick]").exists()).toBe(false);
    const pick = wrapper
      .findAll("tbody th button")
      .find((button) => button.text() === "Pick a dimension")!;
    await pick.trigger("click");
    expect(wrapper.find("[data-pick]").text()).toBe("the tree");
  });

  it("scrolls a long pick list inside the row, so the row stays short", async () => {
    const wrapper = mount(PivotTable, {
      props: {
        id: "t",
        caption: "c",
        rowHeader: "design",
        columns: [column("NL")],
        rows: [row("A", [null])],
      },
      slots: { pick: '<p data-pick="">the tree</p>' },
    });
    await wrapper.find("tbody th button[aria-haspopup]").trigger("click");
    await wrapper
      .findAll("tbody th button")
      .find((button) => button.text() === "Pick a dimension")!
      .trigger("click");
    const scroller = wrapper.find("[data-pick]").element.parentElement!;
    expect(scroller.classList.contains("overflow-y-auto")).toBe(true);
    expect(scroller.classList.contains("max-h-64")).toBe(true);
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
          canExpand: false,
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

describe("expand and collapse", () => {
  it("names + and − by the row they act on", () => {
    const wrapper = mountTable({
      rows: [
        row("A", [null, null], { expanded: true }),
        row("B", [null, null]),
        row("rest", [null, null], { selectable: false, canExpand: false }),
      ],
    });
    const names = wrapper
      .findAll("tbody tr")
      .slice(0, 2)
      .map((tr) => ({
        glyph: tr.find("th button span[aria-hidden]").text(),
        name: tr.find("th button .sr-only").text(),
      }));
    expect(names).toEqual([
      { glyph: "−", name: "Collapse A" },
      { glyph: "+", name: "Expand B" },
    ]);
    const [collapse, expand] = wrapper
      .findAll("tbody tr")
      .map((tr) => tr.find("th button"));
    expect(collapse!.attributes("aria-expanded")).toBe("true");
    expect(expand!.attributes("aria-expanded")).toBe("false");
    expect(expand!.attributes("aria-controls")).toBeUndefined();
  });

  it("a row that cannot be selected shows its hint in view and has no button", () => {
    const wrapper = mountTable({
      rows: [
        row("none", [null, null], {
          selectable: false,
          canExpand: false,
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

  it("a rest row has no menu and no +", () => {
    const wrapper = mountTable({
      rows: [
        row("rest", [null, null], { selectable: false, canExpand: false }),
      ],
    });
    expect(wrapper.findAll("tbody button")).toEqual([]);
    expect(wrapper.find("tbody th").text()).toBe("rest");
  });

  it("emits collapse from the − button and indents a sub-row", async () => {
    const wrapper = mountTable({
      rows: [
        row("A", [null, null], { expanded: true }),
        row("A1", [null, null], { depth: 1 }),
      ],
    });
    await wrapper.find("tbody th button").trigger("click");
    expect(wrapper.emitted("collapseRow")).toEqual([["A"]]);
    const [top, sub] = wrapper.findAll("tbody th");
    expect(top!.attributes("style")).toContain("padding-left: 0.5rem");
    expect(sub!.attributes("style")).toContain("padding-left: 2rem");
  });
});
