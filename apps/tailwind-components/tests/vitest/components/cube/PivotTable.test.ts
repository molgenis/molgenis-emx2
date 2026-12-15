import { flushPromises, mount } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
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

const headName = (th: {
  find: (s: string) => { exists: () => boolean; text: () => string };
  text: () => string;
}) => (th.find("span").exists() ? th.find("span").text() : th.text());

function mountTable(props: Record<string, unknown> = {}) {
  return mount(PivotTable, {
    attachTo: document.body,
    props: {
      id: "t",
      caption: "Design by countries",
      levels: ["design"],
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
    expect(wrapper.findAll("thead tr:last-child th").map(headName)).toEqual([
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
    const trigger = wrapper.find("thead tr:last-child th:nth-child(2) button");
    expect(trigger.attributes("aria-controls")).toBeUndefined();
    await trigger.trigger("click");
    expect(
      wrapper.find(`#${trigger.attributes("aria-controls")}`).exists()
    ).toBe(true);
    const items = wrapper.findAll("thead tr:last-child [id] button");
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

  it("emits the toggle from the parent's spanning cell, which has no indent", async () => {
    const wrapper = mountTable({
      rows: [
        row("A", ["5 collections", null], { open: true }),
        row("A1", ["2 collections", null], { depth: 1 }),
        row("B", ["1 collection", null], { open: false }),
      ],
    });
    await wrapper
      .find("tbody th button[aria-expanded]:not([aria-haspopup])")
      .trigger("click");
    expect(wrapper.emitted("toggleRow")).toEqual([["A"]]);
    expect(wrapper.find("tbody th").attributes("style")).toBeUndefined();
  });
});

describe("one column per row level", () => {
  const mountLevels = () =>
    mountTable({
      levels: ["design", "status"],
      rows: [
        row("A", ["5 collections", null], { open: true }),
        row("A1", ["2 collections", null], { depth: 1 }),
        row("B", ["1 collection", null], { open: false }),
        row("C", ["3 collections", null]),
      ],
      totals: { cells: ["9 collections", null], total: null },
    });

  it("heads each level column with its dimension", () => {
    expect(
      mountLevels().findAll("thead tr:last-child th").slice(0, 2).map(headName)
    ).toEqual(["design", "status"]);
  });

  it("spans a parent over its sub-rows and its Total row, and gives it the parent's own counts", () => {
    const rows = mountLevels().findAll("tbody tr");
    const spanning = rows[0]!.findAll("th");
    expect(spanning[0]!.attributes("rowspan")).toBe("2");
    expect(spanning[0]!.text()).toContain("A");
    expect(spanning[1]!.text()).toBe("A1");
    expect(rows[1]!.find("th").text()).toBe("Total");
    expect(rows[1]!.find("td").text()).toBe("5 collections");
  });

  it("keeps only the Total row of a closed parent, and lets a leaf span the levels", () => {
    const rows = mountLevels().findAll("tbody tr");
    expect(rows[2]!.findAll("th").map((th) => th.text())).toEqual([
      expect.stringContaining("B"),
      "Total",
    ]);
    expect(rows[3]!.find("th").attributes("colspan")).toBe("2");
    expect(rows[4]!.find("th").attributes("colspan")).toBe("2");
    expect(rows[4]!.find("th").text()).toBe("Total");
  });
});

describe("row headers", () => {
  const nested = () =>
    mountTable({
      levels: ["a", "b", "c"],
      rows: [
        row("A", [null, null], { open: true }),
        row("A1", [null, null], { depth: 1, open: true }),
        row("A11", [null, null], { depth: 2 }),
        row("A12", [null, null], { depth: 2 }),
      ],
    });

  it("heads every row it spans with scope row, never rowgroup", () => {
    const heads = nested().findAll("tbody th");
    expect(heads.some((th) => th.attributes("rowspan"))).toBe(true);
    expect(new Set(heads.map((th) => th.attributes("scope")))).toEqual(
      new Set(["row"])
    );
  });
});

describe("rows without a menu", () => {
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
    expect(
      wrapper.find("thead tr:last-child th:nth-child(2)").text()
    ).toContain("Cannot be selected");
  });
});

describe("headers that change the dimensions", () => {
  const paths = [
    { value: "design", label: "Design", path: ["design"], columns: [] },
    { value: "status", label: "Status", path: ["status"], columns: [] },
  ];
  const mounted: ReturnType<typeof mountTable>[] = [];
  const mountHeaders = (props: Record<string, unknown> = {}) => {
    const wrapper = mountTable({
      levels: ["design", "status"],
      columnLabel: "countries",
      paths,
      ...props,
    });
    mounted.push(wrapper);
    return wrapper;
  };
  const settled = async () => {
    await flushPromises();
    await vi.waitFor(() =>
      expect(document.querySelector('li[role="option"]')).not.toBeNull()
    );
  };
  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount());
    document.body.innerHTML = "";
  });
  it("gives each row level a pencil and an ×, and the last one a +", () => {
    const wrapper = mountHeaders();
    const heads = wrapper.findAll("thead tr:last-child th");
    expect(
      heads.slice(0, 2).map((th) => th.findAll("button").map((b) => b.text()))
    ).toEqual([
      ["Change design", "Remove design"],
      ["Change status", "Remove status", "Add row level"],
    ]);
  });

  it("shows no × on a single row level", () => {
    const wrapper = mountHeaders({ levels: ["design"] });
    expect(
      wrapper
        .findAll("thead tr:last-child th")[0]!
        .findAll("button")
        .map((b) => b.text())
    ).toEqual(["Change design", "Add row level"]);
  });

  it("names the column dimension above its members, with a pencil and an ×, over an empty corner", () => {
    const wrapper = mountHeaders();
    const [top] = wrapper.findAll("thead tr");
    const cells = top!.findAll("th, td");
    expect(cells[0]!.text()).toBe("");
    expect(cells[0]!.attributes("colspan")).toBe("2");
    expect(cells[1]!.text()).toContain("countries");
    expect(cells[1]!.attributes("colspan")).toBe("2");
    expect(cells[1]!.findAll("button").map((b) => b.text())).toEqual([
      "Change countries",
      "Remove countries",
    ]);
  });

  it("offers + column when there is no column dimension", () => {
    const wrapper = mountHeaders({ columnLabel: null });
    expect(wrapper.findAll("thead tr")[0]!.text()).toContain("column");
    expect(
      wrapper
        .findAll("thead tr")[0]!
        .findAll("button")
        .map((b) => b.text())
    ).toEqual(["Add column"]);
  });

  it("opens the path list on the page body where the pencil was, and emits the pick", async () => {
    const wrapper = mountHeaders();
    await wrapper
      .findAll("thead button")
      .find((b) => b.text() === "Change status")!
      .trigger("click");
    await settled();
    expect(wrapper.find("thead [role=combobox]").exists()).toBe(true);
    const options = [...document.body.querySelectorAll('li[role="option"]')];
    expect(options.map((o) => o.textContent)).toEqual([
      expect.stringContaining("Design"),
      expect.stringContaining("Status"),
    ]);
    expect(wrapper.element.contains(options[0]!)).toBe(false);
    options[0]!.dispatchEvent(new MouseEvent("click", { bubbles: true }));
    await flushPromises();
    expect(wrapper.emitted("pick")).toEqual([
      [{ kind: "level", index: 1 }, ["design"]],
    ]);
    expect(wrapper.find("thead [role=combobox]").exists()).toBe(false);
  });

  it("emits add, remove and column picks from their own buttons", async () => {
    const wrapper = mountHeaders();
    const pickFirst = async (label: string) => {
      await wrapper
        .findAll("thead button")
        .find((b) => b.text() === label)!
        .trigger("click");
      await settled();
      document.body
        .querySelector('li[role="option"]')!
        .dispatchEvent(new MouseEvent("click", { bubbles: true }));
      await flushPromises();
    };
    await pickFirst("Add row level");
    await pickFirst("Change countries");
    await wrapper
      .findAll("thead button")
      .find((b) => b.text() === "Remove design")!
      .trigger("click");
    await wrapper
      .findAll("thead button")
      .find((b) => b.text() === "Remove countries")!
      .trigger("click");
    expect(wrapper.emitted("pick")).toEqual([
      [{ kind: "addLevel" }, ["design"]],
      [{ kind: "column" }, ["design"]],
    ]);
    expect(wrapper.emitted("remove")).toEqual([
      [{ kind: "level", index: 0 }],
      [{ kind: "column" }],
    ]);
    const bare = mountHeaders({ columnLabel: null });
    await bare
      .findAll("thead button")
      .find((b) => b.text() === "Add column")!
      .trigger("click");
    await settled();
    document.body
      .querySelector('li[role="option"]')!
      .dispatchEvent(new MouseEvent("click", { bubbles: true }));
    await flushPromises();
    expect(bare.emitted("pick")).toEqual([[{ kind: "addColumn" }, ["design"]]]);
  });

  it("closes the list on Escape and puts the focus back on the pencil", async () => {
    const wrapper = mountHeaders();
    await wrapper
      .findAll("thead button")
      .find((b) => b.text() === "Change design")!
      .trigger("click");
    await settled();
    document.body
      .querySelector("#listbox-t-pick-panel")!
      .dispatchEvent(
        new KeyboardEvent("keydown", { key: "Escape", bubbles: true })
      );
    await flushPromises();
    expect(wrapper.find("thead [role=combobox]").exists()).toBe(false);
    expect(document.activeElement).toBe(
      wrapper.findAll("thead button").find((b) => b.text() === "Change design")!
        .element
    );
  });

  it("names a header cell by its dimension only, leaving the controls out of the name", () => {
    const wrapper = mountHeaders();
    const names = wrapper
      .findAll("thead th[aria-labelledby]")
      .map(
        (th) =>
          document.getElementById(th.attributes("aria-labelledby")!)!
            .textContent
      );
    expect(names).toEqual(["countries", "design", "status"]);
    expect(wrapper.find("thead th[scope=colgroup]").exists()).toBe(false);
  });

  it("puts the focus back on the pencil of its own table when two tables share the page", async () => {
    const first = mountHeaders();
    const second = mountTable({
      id: "u",
      levels: ["design"],
      columnLabel: "countries",
      paths,
    });
    mounted.push(second);
    await second
      .findAll("thead button")
      .find((b) => b.text() === "Change design")!
      .trigger("click");
    await settled();
    document.body
      .querySelector("#listbox-u-pick-panel")!
      .dispatchEvent(
        new KeyboardEvent("keydown", { key: "Escape", bubbles: true })
      );
    await flushPromises();
    expect(document.activeElement).toBe(
      second.findAll("thead button").find((b) => b.text() === "Change design")!
        .element
    );
    expect(first.element.contains(document.activeElement)).toBe(false);
  });
});
