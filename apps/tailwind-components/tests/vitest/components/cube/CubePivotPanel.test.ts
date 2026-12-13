import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import CubePivotPanel from "../../../../app/components/cube/CubePivotPanel.vue";
import type { IDimensionNode } from "../../../../app/utils/cube/dimensionNodes";
import type { ICubePanel } from "../../../../types/cube";
import { dimension, resolve } from "../../utils/cube/fixtures";

type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;
type QueryFn = (query: string, signal: AbortSignal) => Promise<unknown>;

const pivotPanel = (over: Partial<PivotPanel> = {}): PivotPanel => ({
  id: "p1",
  kind: "pivot",
  rows: dimension("design"),
  columns: dimension("countries"),
  expanded: [],
  selected: { rows: [], columns: [] },
  ...over,
});

const expandA: PivotPanel["expanded"] = [
  { at: ["A"], by: dimension("subpopulations", "status") },
];

const nodes: IDimensionNode[] = [
  {
    kind: "navigation",
    id: "subpopulations",
    label: "Subpopulations",
    columnType: "REFBACK",
    refSchemaId: "catalogue-demo",
    refTableId: "Subpopulations",
    cubeTypeName: "Subpopulations_cube",
    children: [
      {
        kind: "dimension",
        id: "status",
        label: "Status",
        columnType: "ONTOLOGY",
      },
    ],
  },
];

const named = (field: string, name: string, count: number, extra = {}) => ({
  _count: count,
  [field]: { name },
  ...extra,
});

function fakeCube() {
  const sent: string[] = [];
  const query: QueryFn = async (text) => {
    sent.push(text);
    const cube = (rows: unknown[]) => ({ Collections_cube: rows });
    const cell = (
      design: string | null,
      country: string,
      roots: number,
      extra: Record<string, unknown> = {}
    ) => ({
      _count: roots,
      ...(design === null ? { design: null } : { design: { name: design } }),
      countries: { name: country },
      ...extra,
    });
    if (text.includes("orderby")) {
      if (text.includes("{subpopulations:{status:{name:ASC}}}")) {
        const open = (name: string, count: number) => ({
          _count: count,
          subpopulations: { status: { name } },
        });
        return cube([open("Open", 20), open("Closed", 10)]);
      }
      if (text.includes("{status:{name:ASC}}")) {
        return cube([named("status", "S1", 15), named("status", "S2", 10)]);
      }
      if (text.includes("{countries:{name:ASC}}")) {
        return cube([
          named("countries", "NL", 50),
          named("countries", "DE", 20),
        ]);
      }
      return cube([
        named("design", "A", 40),
        named("design", "B", 30),
        named("design", "C", 10),
      ]);
    }
    const underA = text.includes('design:{name:{equals:"A"}}');
    const underB = text.includes('design:{name:{equals:"B"}}');
    if (text.endsWith("{_count}}")) {
      if (text.includes("status:{_is_null:false}"))
        return cube([{ _count: 28 }]);
      if (text.includes("design:{_is_null:false}"))
        return cube([{ _count: 90 }]);
      return cube([{ _count: underA ? 40 : underB ? 30 : 100 }]);
    }
    if (text.includes("_count design{name}")) {
      return cube([
        cell("A", "NL", 25),
        cell("A", "DE", 5),
        cell("B", "NL", 10),
        cell(null, "NL", 5),
        cell(null, "DE", 5),
      ]);
    }
    if (text.includes("_count subpopulations(")) {
      const sub = (
        status: string,
        country: string,
        roots: number,
        subs: number
      ) => ({
        _count: roots,
        subpopulations: { _count: subs, status: { name: status } },
        countries: { name: country },
      });
      return cube([
        sub("Open", "NL", 3, 4),
        sub("Open", "DE", 2, 2),
        sub("Closed", "NL", 5, 9),
      ]);
    }
    if (text.includes("_count status{name}")) {
      return cube([
        { _count: 6, status: { name: "S1" }, countries: { name: "NL" } },
        { _count: 2, status: { name: "S2" }, countries: { name: "NL" } },
      ]);
    }
    return cube([named("countries", "NL", underB ? 10 : 25)]);
  };
  return { sent, query };
}

const mounted: VueWrapper[] = [];

function mountPanel(query: QueryFn, props: Record<string, unknown> = {}) {
  const wrapper = mount(CubePivotPanel, {
    props: { panel: pivotPanel(), query, resolve, nodes, ...props },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  return wrapper;
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
});

const grid = (wrapper: VueWrapper) =>
  wrapper.findAll("tbody tr").map((tr) => {
    const label = tr.find("th button[aria-haspopup]");
    return [
      (label.exists() ? label.text() : tr.find("th").text()).replace(
        " Show the next 10",
        ""
      ),
      ...tr.findAll("td").map((td) => td.text()),
    ];
  });

describe("top level", () => {
  it("shows the top 10 of the rows and columns, the rest, none and the totals", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    expect(wrapper.findAll("thead th").map((th) => th.text())).toEqual([
      "collections",
      "NL",
      "DE",
      "Total",
    ]);
    expect(grid(wrapper)).toEqual([
      ["A", "25 collections", "5 collections", "40 collections"],
      ["B", "10 collections", "–", "30 collections"],
      ["C", "–", "–", "10 collections"],
      ["rest", "10 collections", "10 collections", "10 collections"],
      ["none", "5 collections", "5 collections", "10 collections"],
      ["Total", "50 collections", "20 collections", "100 collections"],
    ]);
  });

  it("hides the rows that hold only dashes when asked", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    await wrapper.find('input[type="checkbox"]').setValue(true);
    expect(grid(wrapper).map((row) => row[0])).toEqual([
      "A",
      "B",
      "rest",
      "none",
      "Total",
    ]);
  });

  it("selects a row and a column through the label menu", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    const pick = async (selector: string) => {
      await wrapper.find(selector).trigger("click");
      const select = wrapper
        .findAll("button")
        .find((button) => button.text() === "Select")!;
      await select.trigger("click");
    };
    await pick("tbody th button[aria-haspopup]");
    await pick("thead th:nth-child(3) button");
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ selected: { rows: ["A"], columns: [] } })],
      [pivotPanel({ selected: { rows: [], columns: ["DE"] } })],
    ]);
  });

  it("marks the selected rows and columns", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({ selected: { rows: ["B"], columns: ["DE"] } }),
    });
    await flushPromises();
    expect(
      wrapper.findAll("[aria-haspopup]").map((button) => button.text())
    ).toEqual(["NL", "DE (selected)", "A", "B (selected)", "C", "none"]);
  });

  it("shows the backend's message when a query fails", async () => {
    const wrapper = mountPanel(async () => {
      throw new Error("Query timed out after 10 s");
    });
    await flushPromises();
    expect(wrapper.find('[role="alert"]').text()).toContain(
      "Query timed out after 10 s"
    );
    expect(wrapper.find("table").exists()).toBe(false);
  });

  it("drops the answer of a query that a newer one replaced", async () => {
    let release: (value: unknown) => void = () => {};
    const slow = new Promise((resolveSlow) => (release = resolveSlow));
    const query: QueryFn = async (text) => {
      if (text.includes("design") && text.includes("orderby")) {
        await slow;
        return { Collections_cube: [named("design", "Late", 7)] };
      }
      if (text.includes("orderby")) {
        return { Collections_cube: [named("status", "Fresh", 7)] };
      }
      return { Collections_cube: [{ _count: 7 }] };
    };
    const wrapper = mountPanel(query, {
      panel: pivotPanel({ columns: undefined }),
    });
    await flushPromises();
    await wrapper.setProps({
      panel: pivotPanel({ rows: dimension("status"), columns: undefined }),
    });
    await flushPromises();
    release(undefined);
    await flushPromises();
    expect(grid(wrapper).map((row) => row[0])).toEqual(["Fresh"]);
  });

  it("shows the queries it sent", async () => {
    const { sent, query } = fakeCube();
    const wrapper = mountPanel(query);
    await flushPromises();
    await wrapper
      .findAll("button")
      .find((button) => button.text() === "Show query")!
      .trigger("click");
    expect(wrapper.findAll("pre[data-query]").map((pre) => pre.text())).toEqual(
      sent
    );
  });
});

describe("paging into the rest", () => {
  function zoomCube() {
    const sent: string[] = [];
    const base = fakeCube().query;
    const query: QueryFn = async (text, signal) => {
      sent.push(text);
      const cell = (design: string | null, c: string, roots: number) => ({
        _count: roots,
        design: design === null ? null : { name: design },
        countries: { name: c },
      });
      if (text.includes("{design:{name:ASC}}") && text.includes("offset:10")) {
        return {
          Collections_cube: [
            { _count: 7, design: { name: "D" } },
            { _count: 1, design: { name: "E" } },
          ],
        };
      }
      if (text.includes("_count design{name}") && !text.includes("orderby")) {
        return {
          Collections_cube: [
            cell("A", "NL", 25),
            cell("A", "DE", 6),
            cell("B", "NL", 10),
            cell("C", "NL", 5),
            cell("D", "NL", 3),
            cell("D", "DE", 7),
            cell(null, "NL", 5),
            cell(null, "DE", 5),
          ],
        };
      }
      return base(text, signal);
    };
    return { sent, query };
  }

  it("shows the next 10 and what remains of the rest, without the earlier groups and none", async () => {
    const { sent, query } = zoomCube();
    const wrapper = mountPanel(query, { rowOffset: 10 });
    await flushPromises();
    expect(grid(wrapper)).toEqual([
      ["D", "3 collections", "7 collections", "7 collections"],
      ["E", "–", "–", "1 collections"],
      ["rest", "2 collections", "2 collections", "2 collections"],
      ["Total", "50 collections", "20 collections", "100 collections"],
    ]);
    expect(
      sent.filter((text) => text.includes("{design:{name:ASC}}")).length
    ).toBe(2);
  });

  it("asks for the next 10 from the rest row and the rest column, and steps back", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    await wrapper.find("tbody button[data-zoom]").trigger("click");
    expect(wrapper.emitted("update:rowOffset")).toEqual([[10]]);
    expect(wrapper.find("thead button[data-zoom]").exists()).toBe(false);
    await wrapper.setProps({ rowOffset: 10, columnOffset: 20 });
    await flushPromises();
    const back = (label: string) =>
      wrapper
        .findAll("button")
        .find((button) => button.text() === label)!
        .trigger("click");
    await back("Back to previous rows");
    await back("Back to previous columns");
    expect(wrapper.emitted("update:rowOffset")).toEqual([[10], [0]]);
    expect(wrapper.emitted("update:columnOffset")).toEqual([[10]]);
  });
});

describe("nesting", () => {
  it("shows sub-rows indented under the parent with the node counts, keeping the parent's columns", async () => {
    const { sent, query } = fakeCube();
    const wrapper = mountPanel(query, {
      panel: pivotPanel({ expanded: expandA }),
    });
    await flushPromises();
    expect(grid(wrapper)).toEqual([
      ["A", "25 collections", "5 collections", "40 collections"],
      [
        "Open",
        "3 collections · 4 subpopulations",
        "2 collections · 2 subpopulations",
        "20 collections",
      ],
      ["Closed", "5 collections · 9 subpopulations", "–", "10 collections"],
      ["B", "10 collections", "–", "30 collections"],
      ["C", "–", "–", "10 collections"],
      ["rest", "10 collections", "10 collections", "10 collections"],
      ["none", "5 collections", "5 collections", "10 collections"],
      ["Total", "50 collections", "20 collections", "100 collections"],
    ]);
    const parent = wrapper.find("tbody tr th");
    expect(parent.find("button .sr-only").text()).toBe("Collapse A");
    expect(
      wrapper.findAll("tbody tr")[1]!.find("th").attributes("style")
    ).toContain("padding-left: 2rem");
    const subTop = sent.find((text) =>
      text.includes("{subpopulations:{status:{name:ASC}}}")
    )!;
    expect(subTop).toContain('design:{name:{equals:"A"}}');
    const subCells = sent.find(
      (text) =>
        text.includes("_count subpopulations(") && !text.includes("orderby")
    )!;
    expect(subCells).toContain("countries{name}");
    expect(subCells).toContain('design:{name:{equals:"A"}}');
  });

  it("gives a sub-level that splits its roots a rest and none, with cells from the level's own column totals", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({
        expanded: [{ at: ["B"], by: dimension("status") }],
      }),
    });
    await flushPromises();
    expect(grid(wrapper).slice(1, 6)).toEqual([
      ["B", "10 collections", "–", "30 collections"],
      ["S1", "6 collections", "–", "15 collections"],
      ["S2", "2 collections", "–", "10 collections"],
      ["rest", "2 collections", "–", "3 collections"],
      ["none", "–", "–", "2 collections"],
    ]);
    expect(wrapper.findAll("tbody button[data-zoom]")).toHaveLength(1);
  });

  it("offers a sub-row only the dimension picker, because its selection has no place in the panel", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({ expanded: expandA }),
    });
    await flushPromises();
    await wrapper
      .findAll("tbody tr")[1]!
      .find("button[aria-haspopup]")
      .trigger("click");
    const menu = wrapper.findAll("tbody tr")[1]!.findAll("th [id] button");
    expect(menu.map((item) => item.text())).toEqual(["Pick a dimension"]);
  });

  it("opens the dimension tree from + and expands the row through the picked dimension", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    await wrapper.find("tbody th button").trigger("click");
    await wrapper
      .findAll("button")
      .find((button) => button.text() === "Subpopulations")!
      .trigger("click");
    await wrapper
      .findAll("button")
      .find((button) => button.text() === "Status")!
      .trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ expanded: expandA })],
    ]);
  });

  it("collapses a row and its descendants from the − button", async () => {
    const nested: PivotPanel["expanded"] = [
      ...expandA,
      { at: ["A", "Open"], by: dimension("subpopulations", "status") },
      { at: ["B"], by: dimension("status") },
    ];
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({ expanded: nested }),
    });
    await flushPromises();
    await wrapper.find("tbody tr th button").trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ expanded: [nested[2]!] })],
    ]);
  });
});
