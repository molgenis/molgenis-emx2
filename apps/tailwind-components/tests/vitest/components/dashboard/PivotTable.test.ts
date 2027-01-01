import { flushPromises, mount } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import PivotTable from "../../../../app/components/dashboard/PivotTable.vue";
import type {
  IPivotColumn,
  IPivotRow,
} from "../../../../app/utils/dashboard/pivot";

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
      rows: [row("A", ["2", null]), row("B", [null, null])],
      ...props,
    },
  });
}

const grid = (wrapper: ReturnType<typeof mountTable>) =>
  wrapper
    .findAll("tbody tr")
    .map((tr) => [
      tr.find("th button[aria-pressed]").text(),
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
      ["A", "2", "–"],
      ["B", "–", "–"],
    ]);
  });

  it("hides the rows and columns that hold only dashes when the panel says so, and has no toggle of its own", async () => {
    const wrapper = mountTable({ hideEmpty: true });
    expect(wrapper.find('input[type="checkbox"]').exists()).toBe(false);
    expect(grid(wrapper)).toEqual([["A", "2"]]);
    expect(wrapper.findAll("thead tr:last-child th").map(headName)).toEqual([
      "design",
      "NL",
    ]);
  });

  describe("with totals", () => {
    const totals = { cells: ["2", "–"], total: "2" };
    const withTotals = (rows: IPivotRow[], over = {}) =>
      mountTable({
        hideEmpty: true,
        totals,
        rows: rows.map((r) => ({ ...r, total: r.total ?? "0" })),
        ...over,
      });
    const headers = (wrapper: ReturnType<typeof mountTable>) =>
      wrapper.findAll("thead tr:last-child th").map(headName);
    const lastRow = (wrapper: ReturnType<typeof mountTable>) =>
      wrapper
        .findAll("tbody tr")
        .at(-1)!
        .findAll("th, td")
        .map((cell) => cell.text());

    it("keeps the Total column and the Total row when empty rows and columns go", () => {
      const wrapper = withTotals([row("A", ["2", null], { total: "2" })]);
      expect(headers(wrapper)).toEqual(["design", "NL", "Total"]);
      expect(lastRow(wrapper)).toEqual(["Total", "2", "2"]);
    });

    it("keeps them when every column is empty, and a total column that still spans something", () => {
      const wrapper = withTotals([row("A", [null, null], { total: "5" })], {
        totals: { cells: ["–", "–"], total: "5" },
      });
      expect(headers(wrapper)).toEqual(["design", "Total"]);
      expect(lastRow(wrapper)).toEqual(["Total", "5"]);
      expect(
        wrapper
          .findAll("thead tr:first-child th")
          .map((th) => th.attributes("colspan"))
      ).not.toContain("0");
    });

    it("never hides a row by its total, only by its member cells", () => {
      const wrapper = withTotals([
        row("A", ["2", null], { total: "2" }),
        row("B", [null, null], { total: "7" }),
      ]);
      const heads = wrapper
        .findAll("tbody tr")
        .map((tr) => tr.find("th").text());
      expect(heads).toEqual(["A", "Total"]);
    });
  });
});

describe("selecting by the label", () => {
  it("toggles a row at once from its label, with no menu, and says whether it is pressed", async () => {
    const wrapper = mountTable({
      rows: [row("A", ["2", null], { selected: true }), row("B", [null, null])],
    });
    const [a, b] = wrapper.findAll("tbody th button[aria-pressed]");
    expect(a!.attributes("aria-pressed")).toBe("true");
    expect(b!.attributes("aria-pressed")).toBe("false");
    expect(a!.attributes("aria-haspopup")).toBeUndefined();
    expect(a!.attributes("aria-expanded")).toBeUndefined();
    await b!.trigger("click");
    expect(wrapper.emitted("selectRow")).toEqual([["B"]]);
    expect(wrapper.findAll("tbody th button").map((x) => x.text())).toEqual([
      "A",
      "B",
    ]);
  });

  it("toggles a column at once from its header", async () => {
    const wrapper = mountTable({
      columns: [column("NL", { selected: true }), column("DE")],
    });
    const [nl, de] = wrapper.findAll(
      "thead tr:last-child th button[aria-pressed]"
    );
    expect(nl!.attributes("aria-pressed")).toBe("true");
    expect(de!.attributes("aria-pressed")).toBe("false");
    await de!.trigger("click");
    expect(wrapper.emitted("selectColumn")).toEqual([["DE"]]);
    expect(
      wrapper.findAll("thead tr:last-child th button[aria-pressed]")
    ).toHaveLength(2);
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
      .map((tr) => tr.find("th button[aria-expanded]"));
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
        row("A", ["5", null], { open: true }),
        row("A1", ["2", null], { depth: 1 }),
        row("B", ["1", null], { open: false }),
      ],
    });
    await wrapper.find("tbody th button[aria-expanded]").trigger("click");
    expect(wrapper.emitted("toggleRow")).toEqual([["A"]]);
    expect(wrapper.find("tbody th").attributes("style")).toBeUndefined();
  });
});

describe("one column per row level", () => {
  const mountLevels = () =>
    mountTable({
      levels: ["design", "status"],
      rows: [
        row("A", ["5", null], { open: true }),
        row("A1", ["2", null], { depth: 1 }),
        row("A2", ["3", null], { depth: 1 }),
        row("B", ["1", null], { open: false }),
        row("C", ["3", null]),
      ],
      totals: { cells: ["9", null], total: null },
    });

  it("heads each level column with its dimension", () => {
    expect(
      mountLevels().findAll("thead tr:last-child th").slice(0, 2).map(headName)
    ).toEqual(["design", "status"]);
  });

  it("spans a parent over its sub-rows and its Total row, and gives it the parent's own counts", () => {
    const rows = mountLevels().findAll("tbody tr");
    const spanning = rows[0]!.findAll("th");
    expect(spanning[0]!.attributes("rowspan")).toBe("3");
    expect(spanning[0]!.text()).toContain("A");
    expect(spanning[1]!.text()).toBe("A1");
    expect(rows[2]!.find("th").text()).toBe("Total");
    expect(rows[2]!.find("td").text()).toBe("5");
  });

  it("keeps only the Total row of a closed parent, and lets a leaf span the levels", () => {
    const rows = mountLevels().findAll("tbody tr");
    expect(rows[3]!.findAll("th").map((th) => th.text())).toEqual([
      expect.stringContaining("B"),
      "Total",
    ]);
    expect(rows[4]!.find("th").attributes("colspan")).toBe("2");
    expect(rows[5]!.find("th").attributes("colspan")).toBe("2");
    expect(rows[5]!.find("th").text()).toBe("Total");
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
  it("a row that cannot be selected has no button and no hint", () => {
    const wrapper = mountTable({
      rows: [row("none", [null, null], { selectable: false })],
      columns: [column("none", { selectable: false })],
    });
    expect(wrapper.findAll("tbody button")).toEqual([]);
    expect(wrapper.find("tbody th").text()).toBe("none");
    expect(wrapper.find("thead tr:last-child th:nth-child(2)").text()).toBe(
      "none"
    );
  });
});

describe("removing a dimension from the headers", () => {
  const removeButtons = (wrapper: ReturnType<typeof mountTable>) =>
    wrapper.findAll("thead button").filter((button) => {
      return button.text()?.startsWith("Remove ");
    });

  it("puts a named cross on each row level, and reports the index of the one pressed", async () => {
    const wrapper = mountTable({ levels: ["Design", "Status"] });
    const names = removeButtons(wrapper).map((button) => button.text());
    expect(names).toEqual([
      "Remove row level Design",
      "Remove row level Status",
    ]);
    await removeButtons(wrapper)[1]!.trigger("click");
    expect(wrapper.emitted("removeLevel")).toEqual([[1]]);
    expect(wrapper.emitted("removeColumn")).toBeUndefined();
  });

  it("puts a cross on the column header when there is a column dimension, and none when there is not", async () => {
    const bare = mountTable();
    expect(
      removeButtons(bare).some((button) =>
        button.text()?.startsWith("Remove column")
      )
    ).toBe(false);

    const wrapper = mountTable({ columnLabel: "Countries" });
    const cross = removeButtons(wrapper).find(
      (button) => button.text() === "Remove column Countries"
    )!;
    await cross.trigger("click");
    expect(wrapper.emitted("removeColumn")).toEqual([[]]);
    expect(wrapper.emitted("removeLevel")).toBeUndefined();
  });

  it("keeps the header names free of the crosses", () => {
    const wrapper = mountTable({
      levels: ["Design"],
      columnLabel: "Countries",
    });
    const name = wrapper.find("#t-level-0-name");
    expect(name.text()).toBe("Design");
    expect(wrapper.find("#t-column-name").text()).toBe("Countries");
  });
});

describe("subtotals", () => {
  const nestedRows = [
    row("A", ["1", null], { open: true }),
    row("a1", ["1", null], { depth: 1 }),
    row("a2", ["1", null], { depth: 1 }),
    row("B", ["2", null]),
  ];

  it("shows the Total row that closes an open block, and leaves it out when subtotals are hidden", async () => {
    const wrapper = mountTable({ levels: ["X", "Y"], rows: nestedRows });
    const totals = () =>
      wrapper.findAll("tbody th").filter((th) => th.text() === "Total");
    expect(totals()).toHaveLength(1);
    await wrapper.setProps({ hideSubtotals: true });
    expect(totals()).toHaveLength(0);
    expect(wrapper.findAll("tbody tr")).toHaveLength(3);
  });
});

describe("the empty group", () => {
  it("shows a row and a column that hold no value in italics with the muted colour, and a real term named none as any other", () => {
    const wrapper = mountTable({
      rows: [
        row("<empty>", [null, null], { selectable: false, empty: true }),
        row("none", [null, null], { selectable: false }),
      ],
      columns: [
        column("<empty>", { selectable: false, empty: true }),
        column("none", { selectable: false }),
      ],
    });
    const [empty, real] = wrapper.findAll("tbody th span");
    expect(empty!.text()).toBe("<empty>");
    expect(empty!.classes()).toEqual(
      expect.arrayContaining(["italic", "text-input-description"])
    );
    expect(real!.classes()).not.toContain("italic");
    const heads = wrapper
      .findAll("thead tr:last-child th span")
      .filter((head) => ["<empty>", "none"].includes(head.text()));
    expect(
      heads.map((head) => [head.text(), head.classes().includes("italic")])
    ).toEqual([
      ["<empty>", true],
      ["none", false],
    ]);
    expect(wrapper.find("tbody th span").element.innerHTML).toBe(
      "&lt;empty&gt;"
    );
  });

  it("does the same for a selectable row and column", () => {
    const wrapper = mountTable({
      rows: [row("<empty>", [null, null], { selectable: true, empty: true })],
      columns: [column("<empty>", { selectable: true, empty: true })],
    });
    expect(wrapper.get("tbody th button").classes()).toContain("italic");
    expect(
      wrapper.get("thead tr:last-child th button[aria-pressed]").classes()
    ).toContain("italic");
  });
});
