import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import CubePivotPanel from "../../../../app/components/cube/CubePivotPanel.vue";
import type { IDimensionNode } from "../../../../app/utils/cube/dimensionNodes";
import type { ICubePanel } from "../../../../types/cube";
import { dimension, resolve } from "../../utils/cube/fixtures";

type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;
type QueryFn = (query: string, signal: AbortSignal) => Promise<unknown>;
type Groups = [string, number][];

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

const designs: Groups = [
  ["A", 40],
  ["B", 30],
  ["C", 20],
];
const letters = "ABCDEFGHIJKL".split("");
const manyDesigns: Groups = letters.map((name, i) => [
  name,
  [20, 18, 15, 12, 10, 8, 6, 4, 3, 2, 1, 1][i]!,
]);
const countries: Groups = [
  ["NL", 50],
  ["DE", 20],
];
const statuses: Groups = [
  ...[6, 5, 4, 3, 2, 2, 2, 1, 1, 1, 1].map(
    (count, i) => [`S${i + 1}`, count] as [string, number]
  ),
];

const window = <T>(list: T[], text: string): T[] => {
  const offset = Number(/offset:(\d+)/.exec(text)?.[1] ?? 0);
  const limit = Number(/limit:(\d+)/.exec(text)?.[1] ?? 10);
  return list.slice(offset, offset + limit);
};

interface IFake {
  designs?: Groups;
  countries?: Groups;
  total?: number;
  withValueDesign?: number;
  withValueCountry?: number;
}

function fakeCube(over: IFake = {}) {
  const sent: string[] = [];
  const designList = over.designs ?? designs;
  const countryList = over.countries ?? countries;
  const query: QueryFn = async (text) => {
    sent.push(text);
    const cube = (rows: unknown[]) => ({ Collections_cube: rows });
    const named = (field: string, [name, count]: [string, number]) => ({
      _count: count,
      [field]: { name },
    });
    const underA = text.includes('design:{name:{equals:"A"}}');
    const underB = text.includes('design:{name:{equals:"B"}}');
    if (text.includes("orderby")) {
      if (text.includes("{subpopulations:{status:{name:ASC}}}")) {
        return cube([
          { _count: 20, subpopulations: { status: { name: "Open" } } },
          { _count: 10, subpopulations: { status: { name: "Closed" } } },
        ]);
      }
      if (text.includes("{status:{name:ASC}}")) {
        return cube(window(statuses, text).map((g) => named("status", g)));
      }
      if (text.includes("{countries:{name:ASC}}")) {
        return cube(
          window(countryList, text).map((g) => named("countries", g))
        );
      }
      return cube(window(designList, text).map((g) => named("design", g)));
    }
    if (text.endsWith("{_count}}")) {
      const total = underA ? 40 : underB ? 30 : over.total ?? 100;
      if (!text.includes("_is_null:false")) return cube([{ _count: total }]);
      if (text.includes("subpopulations:{status"))
        return cube([{ _count: 30 }]);
      if (text.includes("status:{_is_null:false}"))
        return cube([{ _count: 28 }]);
      if (text.includes("design:{_is_null:false}")) {
        return cube([{ _count: over.withValueDesign ?? 90 }]);
      }
      return cube([{ _count: over.withValueCountry ?? 80 }]);
    }
    if (text.includes("_count design{name}")) {
      const cell = (
        design: string | null,
        country: string | null,
        n: number
      ) => ({
        _count: n,
        design: design === null ? null : { name: design },
        countries: country === null ? null : { name: country },
      });
      if (over.designs) {
        return cube([
          ...over.designs.flatMap(([name, count]) => [
            cell(name, "NL", Math.ceil(count / 2)),
            cell(name, "DE", Math.floor(count / 2)),
          ]),
          cell(null, "NL", 3),
          cell(null, "DE", 2),
        ]);
      }
      return cube([
        cell("A", "NL", 25),
        cell("A", "DE", 5),
        cell("A", null, 10),
        cell("B", "NL", 10),
        cell("B", null, 8),
        cell("C", "NL", 10),
        cell("C", "DE", 10),
        cell("C", null, 2),
        cell(null, "NL", 5),
        cell(null, "DE", 5),
      ]);
    }
    if (text.includes("_count subpopulations(")) {
      const sub = (
        status: string | null,
        country: string,
        roots: number,
        subs: number
      ) => ({
        _count: roots,
        subpopulations:
          status === null ? null : { _count: subs, status: { name: status } },
        countries: { name: country },
      });
      return cube([
        sub("Open", "NL", 3, 4),
        sub("Open", "DE", 2, 2),
        sub("Closed", "NL", 5, 9),
        sub(null, "NL", 9, 0),
      ]);
    }
    if (text.includes("_count status{name}")) {
      const cell = (status: string, n: number) => ({
        _count: n,
        status: { name: status },
        countries: { name: "NL" },
      });
      return cube([cell("S1", 6), cell("S2", 2)]);
    }
    return cube([{ _count: 10, countries: { name: "NL" } }]);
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

const button = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((b) => b.text() === label)!;

describe("top level", () => {
  it("shows the top 10 of the rows and columns, none on both axes, and the totals", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    expect(wrapper.findAll("thead th").map((th) => th.text())).toEqual([
      "collections",
      "NL",
      "DE",
      "none",
      "Total",
    ]);
    expect(grid(wrapper)).toEqual([
      [
        "A",
        "25 collections",
        "5 collections",
        "10 collections",
        "40 collections",
      ],
      ["B", "10 collections", "–", "8 collections", "30 collections"],
      [
        "C",
        "10 collections",
        "10 collections",
        "2 collections",
        "20 collections",
      ],
      ["none", "5 collections", "5 collections", "–", "10 collections"],
      [
        "Total",
        "50 collections",
        "20 collections",
        "20 collections",
        "100 collections",
      ],
    ]);
    expect(wrapper.text()).not.toContain("Rows within");
  });

  it("renders the actions slot inside the panel's header", async () => {
    const wrapper = mount(CubePivotPanel, {
      props: { panel: pivotPanel(), query: fakeCube().query, resolve, nodes },
      slots: { actions: '<button type="button">Remove panel</button>' },
      attachTo: document.body,
    });
    mounted.push(wrapper);
    await flushPromises();
    expect(wrapper.find("section header").text()).toContain("Remove panel");
  });

  it("selects a row and a column through the label menu", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    const pick = async (selector: string) => {
      await wrapper.find(selector).trigger("click");
      await button(wrapper, "Select").trigger("click");
    };
    await pick("tbody th button[aria-haspopup]");
    await pick("thead th:nth-child(3) button");
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ selected: { rows: ["A"], columns: [] } })],
      [pivotPanel({ selected: { rows: [], columns: ["DE"] } })],
    ]);
  });

  it("marks the selected rows and columns, and none only when none is selected", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({ selected: { rows: ["B", null], columns: ["DE"] } }),
    });
    await flushPromises();
    expect(
      wrapper.findAll("[aria-haspopup]").map((button) => button.text())
    ).toEqual([
      "NL",
      "DE (selected)",
      "none",
      "A",
      "B (selected)",
      "C",
      "none (selected)",
    ]);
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
    const fresh = fakeCube().query;
    const query: QueryFn = async (text, signal) => {
      if (text.includes("{design:{name:ASC}}")) {
        await slow;
        return { Collections_cube: [{ _count: 7, design: { name: "Late" } }] };
      }
      return fresh(text, signal);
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
    expect(grid(wrapper).map((row) => row[0])).toEqual([
      "S1",
      "S2",
      "S3",
      "S4",
      "S5",
      "S6",
      "S7",
      "S8",
      "S9",
      "S10",
      "Other groups",
      "none",
    ]);
  });

  it("shows the queries it sent", async () => {
    const { sent, query } = fakeCube();
    const wrapper = mountPanel(query);
    await flushPromises();
    await button(wrapper, "Show query").trigger("click");
    expect(
      wrapper
        .findAll("pre[data-query]")
        .map((pre) => pre.text())
        .sort()
    ).toEqual([...new Set(sent)].sort());
  });
});

describe("paging into the rest", () => {
  const zoomCube = () =>
    fakeCube({
      designs: manyDesigns,
      total: 105,
      withValueDesign: 100,
      withValueCountry: 105,
    });

  it("shows the rest and none after the top 10, and asks for the next 10 from the rest row", async () => {
    const wrapper = mountPanel(zoomCube().query);
    await flushPromises();
    const rows = grid(wrapper);
    expect(rows.slice(-3).map((row) => [row[0], row.at(-1)])).toEqual([
      ["Other groups", "2 collections"],
      ["none", "5 collections"],
      ["Total", "105 collections"],
    ]);
    await wrapper.find("tbody button[data-zoom]").trigger("click");
    expect(wrapper.emitted("update:rowOffset")).toEqual([[10]]);
  });

  it("zooms in: the next 10 rows without the earlier groups and none, a caption, totals that sum what is shown, and the singular for 1", async () => {
    const { sent, query } = zoomCube();
    const wrapper = mountPanel(query);
    await flushPromises();
    await wrapper.setProps({ rowOffset: 10 });
    await flushPromises();
    expect(grid(wrapper)).toEqual([
      ["K", "1 collection", "–", "1 collection"],
      ["L", "1 collection", "–", "1 collection"],
      ["Total", "2 collections", "–", "2 collections"],
    ]);
    expect(wrapper.text()).toContain("Rows within the other 2 of 105");
    expect(
      sent.filter((text) => text.includes("{design:{name:ASC}}"))
    ).toHaveLength(2);
    await button(wrapper, "Back to previous rows").trigger("click");
    expect(wrapper.emitted("update:rowOffset")).toEqual([[0]]);
  });

  it("ignores a second click on the rest while the next page loads", async () => {
    const base = zoomCube().query;
    const query: QueryFn = (text, signal) =>
      text.includes("{design:{name:ASC}}") && text.includes("offset:10")
        ? new Promise(() => {})
        : base(text, signal);
    const wrapper = mountPanel(query);
    await flushPromises();
    await wrapper.find("tbody button[data-zoom]").trigger("click");
    await wrapper.setProps({ rowOffset: 10 });
    await wrapper.find("tbody button[data-zoom]").trigger("click");
    expect(wrapper.emitted("update:rowOffset")).toEqual([[10]]);
  });

  it("goes back to the first page of the rows and columns when the filter or a dimension changes", async () => {
    const { sent, query } = zoomCube();
    const wrapper = mountPanel(query, { rowOffset: 10, columnOffset: 10 });
    await flushPromises();
    const before = sent.length;
    await wrapper.setProps({ filter: { status: { name: { equals: "X" } } } });
    await flushPromises();
    const pages = sent
      .slice(before)
      .filter((text) => text.includes("orderby"))
      .map((text) => /offset:(\d+)/.exec(text)?.[1]);
    expect(pages.length).toBeGreaterThan(0);
    expect(new Set(pages)).toEqual(new Set(["0"]));
    expect(wrapper.emitted("update:rowOffset")).toEqual([[0]]);
    expect(wrapper.emitted("update:columnOffset")).toEqual([[0]]);
    await wrapper.setProps({ rowOffset: 10 });
    await flushPromises();
    await wrapper.setProps({
      panel: pivotPanel({ rows: dimension("status") }),
    });
    await flushPromises();
    expect(wrapper.emitted("update:rowOffset")).toEqual([[0], [0]]);
  });

  it("does not highlight the rest when none is selected", async () => {
    const wrapper = mountPanel(zoomCube().query, {
      panel: pivotPanel({ selected: { rows: [null], columns: [] } }),
    });
    await flushPromises();
    const marked = wrapper.findAll("tbody th.bg-hover").map((th) => th.text());
    expect(marked).toHaveLength(1);
    expect(marked[0]).toContain("none");
  });
});

describe("show more on an axis whose groups overlap", () => {
  const eleven: Groups = Array.from(
    { length: 11 },
    (_, i) => [`C${i + 1}`, 20 - i] as [string, number]
  );
  const table: [string, Partial<PivotPanel>, string, string][] = [
    [
      "columns",
      { columns: dimension("countries") },
      "Show more columns",
      "update:columnOffset",
    ],
    [
      "rows",
      { rows: dimension("countries"), columns: undefined },
      "Show more rows",
      "update:rowOffset",
    ],
  ];
  it.each(table)("%s", async (_name, panel, label, event) => {
    const wrapper = mountPanel(fakeCube({ countries: eleven }).query, {
      panel: pivotPanel(panel),
    });
    await flushPromises();
    await button(wrapper, label).trigger("click");
    expect(wrapper.emitted(event)).toEqual([[10]]);
    expect(wrapper.text()).toContain("none");
    expect(wrapper.text()).not.toContain("Other groups");
  });
});

describe("paging inside a sub-level", () => {
  const eleven: Groups = Array.from(
    { length: 11 },
    (_, i) => [`C${i + 1}`, 20 - i] as [string, number]
  );
  const overlapUnder = (...ats: string[]): PivotPanel["expanded"] =>
    ats.map((at) => ({ at: [at], by: dimension("countries") }));
  const inTable = (wrapper: VueWrapper, label: string) =>
    wrapper
      .findAll("tbody button")
      .filter((entry) => entry.text().startsWith(label));

  it("shows more sub-rows of an overlap level as a row after them, in memory, for that parent only", async () => {
    const { sent, query } = fakeCube({ countries: eleven });
    const wrapper = mountPanel(query, {
      panel: pivotPanel({
        columns: undefined,
        expanded: overlapUnder("A", "B"),
      }),
    });
    await flushPromises();
    expect(wrapper.find("table").text()).not.toContain("C11");
    const more = inTable(wrapper, "Show more");
    expect(more).toHaveLength(2);
    await more[0]!.trigger("click");
    await flushPromises();
    expect(wrapper.find("table").text()).toContain("C11");
    const paged = (design: string) =>
      sent.some(
        (text) =>
          text.includes(`design:{name:{equals:"${design}"}}`) &&
          text.includes("{countries:{name:ASC}}") &&
          text.includes("offset:10")
      );
    expect(paged("A")).toBe(true);
    expect(paged("B")).toBe(false);
    expect(wrapper.emitted("update:rowOffset")).toBeUndefined();
    expect(wrapper.emitted("update:panel")).toBeUndefined();
  });

  it("zooms into the rest of a split level and goes back, from rows of that level", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({
        columns: undefined,
        expanded: [{ at: ["A"], by: dimension("status") }],
      }),
    });
    await flushPromises();
    const zoom = wrapper.findAll("tbody button[data-zoom]");
    expect(zoom).toHaveLength(1);
    await zoom[0]!.trigger("click");
    await flushPromises();
    expect(wrapper.find("table").text()).toContain("S11");
    await inTable(wrapper, "Back to previous")[0]!.trigger("click");
    await flushPromises();
    expect(wrapper.find("table").text()).not.toContain("S11");
    expect(inTable(wrapper, "Back to previous")).toHaveLength(0);
  });

  it("offers no paging for a level whose parent row the top-level zoom hides", async () => {
    const wrapper = mountPanel(
      fakeCube({ designs: manyDesigns, total: 105, countries: eleven }).query,
      {
        rowOffset: 10,
        panel: pivotPanel({
          columns: undefined,
          expanded: overlapUnder("A"),
        }),
      }
    );
    await flushPromises();
    expect(
      wrapper.findAll("tbody th").some((th) => th.text().endsWith("K"))
    ).toBe(true);
    expect(inTable(wrapper, "Show more")).toHaveLength(0);
    expect(inTable(wrapper, "Back to previous")).toHaveLength(0);
  });

  it("asks for no stale page after a filter change that clears a paged level", async () => {
    const { sent, query } = fakeCube({
      designs: manyDesigns,
      total: 105,
      countries: eleven,
    });
    const wrapper = mountPanel(query, {
      panel: pivotPanel({ columns: undefined, expanded: overlapUnder("A") }),
    });
    await flushPromises();
    await inTable(wrapper, "Show more")[0]!.trigger("click");
    await flushPromises();
    await wrapper.setProps({ rowOffset: 10 });
    await flushPromises();
    const before = sent.length;
    await wrapper.setProps({ filter: { status: { name: { equals: "X" } } } });
    await flushPromises();
    expect(
      sent
        .slice(before)
        .filter(
          (text) =>
            text.includes("{design:{name:ASC}}") && /offset:10/.test(text)
        )
    ).toEqual([]);
  });
});

describe("nesting", () => {
  it("shows sub-rows indented under the parent with the node counts and none, keeping the parent's columns", async () => {
    const { sent, query } = fakeCube();
    const wrapper = mountPanel(query, {
      panel: pivotPanel({ expanded: expandA }),
    });
    await flushPromises();
    expect(grid(wrapper).slice(0, 5)).toEqual([
      [
        "A",
        "25 collections",
        "5 collections",
        "10 collections",
        "40 collections",
      ],
      [
        "Open",
        "3 collections · 4 subpopulations",
        "2 collections · 2 subpopulations",
        "–",
        "20 collections",
      ],
      [
        "Closed",
        "5 collections · 9 subpopulations",
        "–",
        "–",
        "10 collections",
      ],
      ["none", "–", "–", "–", "10 collections"],
      ["B", "10 collections", "–", "8 collections", "30 collections"],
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

  it("shows none under a list as text with a title, so it cannot be selected or expanded", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({ expanded: expandA }),
    });
    await flushPromises();
    const none = wrapper.findAll("tbody tr")[3]!;
    expect(none.find("th button").exists()).toBe(false);
    expect(none.find("th [title]").attributes("title")).toMatch(
      /Cannot be selected/
    );
  });

  it("gives a sub-level that splits its roots a rest and none, with cells from the level's own column totals", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({
        expanded: [{ at: ["B"], by: dimension("status") }],
      }),
    });
    await flushPromises();
    const rows = grid(wrapper);
    expect(rows.slice(1, 4)).toEqual([
      ["B", "10 collections", "–", "8 collections", "30 collections"],
      ["S1", "6 collections", "–", "–", "6 collections"],
      ["S2", "2 collections", "–", "–", "5 collections"],
    ]);
    expect(rows.slice(12, 14)).toEqual([
      ["Other groups", "2 collections", "–", "–", "1 collection"],
      ["none", "–", "–", "–", "2 collections"],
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
    await button(wrapper, "Subpopulations").trigger("click");
    await button(wrapper, "Status").trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ expanded: expandA })],
    ]);
  });

  const nested: PivotPanel["expanded"] = [
    ...expandA,
    { at: ["A", "Open"], by: dimension("subpopulations", "status") },
    { at: ["B"], by: dimension("status") },
  ];

  it("collapses a row and its descendants from the − button", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({ expanded: nested }),
    });
    await flushPromises();
    await wrapper.find("tbody tr th button").trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ expanded: [nested[2]!] })],
    ]);
  });

  it("drops the descendants of a row when a new dimension is picked for it", async () => {
    const wrapper = mountPanel(fakeCube().query, {
      panel: pivotPanel({ expanded: nested }),
    });
    await flushPromises();
    await wrapper.find("tbody tr th button[aria-haspopup]").trigger("click");
    await button(wrapper, "Pick a dimension").trigger("click");
    await button(wrapper, "Subpopulations").trigger("click");
    await button(wrapper, "Status").trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ expanded: [nested[2]!, nested[0]!] })],
    ]);
  });
});
