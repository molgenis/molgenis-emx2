import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import CubePanel from "../../../../app/components/cube/CubePanel.vue";
import CubePivotPanel from "../../../../app/components/cube/CubePivotPanel.vue";
import InputListbox from "../../../../app/components/input/Listbox.vue";
import {
  loadSamplePaths,
  sampleQuery,
} from "../../../../app/utils/cube/sampleCube";
import type { ICubePanel, ICubeRow } from "../../../../types/cube";
import { columnsOf, dimension, resolve } from "../../utils/cube/fixtures";

type ChartPanel = Extract<ICubePanel, { kind: "chart" }>;
type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;

const rowsOf = async (text: string): Promise<ICubeRow[]> => {
  const answer = (await sampleQuery(text)) as Record<string, ICubeRow[]>;
  return Object.values(answer)[0]!;
};

const top10 = (field: string, filter = "") =>
  `{Collections_cube(${filter}orderby:[{_count:DESC},{${field}:{name:ASC}}],limit:10,offset:0){_count ${field}{name label}}}`;

describe("sample cube answers", () => {
  it("counts the roots, and answers one row of 0 when none pass the filter, as the backend does", async () => {
    expect(await rowsOf("{Collections_cube{_count}}")).toEqual([
      { _count: 60 },
    ]);
    expect(
      await rowsOf(
        '{Collections_cube(filter:{status:{name:{equals:"Nope"}}}){_count}}'
      )
    ).toEqual([{ _count: 0 }]);
  });

  it("counts the members of a linked table without grouping, along a path", async () => {
    expect(await rowsOf("{Collections_cube{subpopulations{_count}}}")).toEqual([
      { subpopulations: { _count: 90 } },
    ]);
    expect(
      await rowsOf(
        '{Collections_cube(filter:{status:{name:{equals:"Nope"}}}){subpopulations{_count}}}'
      )
    ).toEqual([{ subpopulations: { _count: 0 } }]);
  });

  it("orders groups by count descending, and the groups of a splitting dimension add up", async () => {
    const rows = await rowsOf(top10("status"));
    const counts = rows.map((row) => row._count!);
    expect(counts).toEqual([...counts].sort((a, b) => b - a));
    const all = await rowsOf(
      "{Collections_cube{_count status{name}}}".replace(
        "Collections_cube",
        "Collections_cube(orderby:[{_count:DESC}])"
      )
    );
    expect(all.reduce((sum, row) => sum + row._count!, 0)).toBe(60);
    expect(all.find((row) => row.status === null)?._count).toBe(4);
  });

  it("orders by name when the query holds no count order, with none last", async () => {
    const rows = await rowsOf(
      "{Collections_cube(orderby:[{status:{label:ASC,name:ASC}}]){_count status{name label}}}"
    );
    const names = rows.map(
      (row) => (row.status as { name: string } | null)?.name
    );
    expect(names.at(-1)).toBeUndefined();
    const real = names.slice(0, -1) as string[];
    expect(real).toEqual([...real].sort());
  });

  it("answers a filter on a list with some-member semantics", async () => {
    const [filtered] = await rowsOf(
      '{Collections_cube(filter:{countries:{name:{equals:"Netherlands"}}}){_count}}'
    );
    const byCountry = await rowsOf(
      '{Collections_cube(filter:{countries:{name:{equals:"Netherlands"}}}){_count countries{name}}}'
    );
    const netherlands = byCountry.find(
      (row) => (row.countries as { name: string })?.name === "Netherlands"
    );
    expect(netherlands?._count).toBe(filtered!._count);
    expect(
      byCountry.reduce((sum, row) => sum + row._count!, 0)
    ).toBeGreaterThan(filtered!._count!);
  });

  it("counts the members of one group without leaking into its neighbours", async () => {
    const nl = '{countries:{name:{equals:"Netherlands"}}}';
    const [alone] = await rowsOf(
      `{Collections_cube(filter:${nl}){_count subpopulations{_count}}}`
    );
    const split = await rowsOf(
      `{Collections_cube(filter:${nl}){_count countries{name} subpopulations{_count status{name}}}}`
    );
    const inNetherlands = split
      .filter((row) => (row.countries as ICubeRow).name === "Netherlands")
      .reduce(
        (sum, row) => sum + ((row.subpopulations as ICubeRow)?._count ?? 0),
        0
      );
    expect(inNetherlands).toBe((alone!.subpopulations as ICubeRow)._count);
  });

  it("counts members inside a cell next to the roots", async () => {
    const rows = await rowsOf(
      "{Collections_cube{_count subpopulations{_count status{name}}}}"
    );
    const members = rows.reduce(
      (sum, row) =>
        sum + ((row.subpopulations as ICubeRow | null)?._count ?? 0),
      0
    );
    expect(members).toBe(90);
    expect(await rowsOf("{Subpopulations_cube{_count}}")).toEqual([
      { _count: 90 },
    ]);
  });
});

const mounted: VueWrapper[] = [];
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
});

const track = (wrapper: VueWrapper) => {
  mounted.push(wrapper);
  return wrapper;
};

const chart = (path: string[], over: Partial<ChartPanel> = {}): ChartPanel => ({
  id: "p1",
  kind: "chart",
  layout: { height: "full", width: 1 },
  dimension: dimension(...path),
  view: "chart",
  drill: [],
  order: "count",
  selected: [],
  ...over,
});

const mountChart = (path: string[], over: Partial<ChartPanel> = {}) =>
  track(
    mount(CubePanel, {
      props: {
        root: "Collections",
        panel: chart(path, over),
        query: sampleQuery,
        columns: path.map((id) => columnsOf[id]!),
      },
      attachTo: document.body,
    })
  );

describe("sample page components", () => {
  it("shows the dimension picker: a Listbox of paths with their type and description", async () => {
    const options = await loadSamplePaths("Collections");
    const wrapper = track(
      mount(InputListbox, {
        props: { id: "paths", options, enableSearch: true },
      })
    );
    const items = wrapper.findAll("li[role=option]");
    expect(items.map((item) => item.find("span").text())).toEqual([
      "Countries",
      "Design",
      "Status",
      "Subpopulations › Countries",
      "Subpopulations › Status",
    ]);
    expect(items[1]!.find(".sr-only").text()).toContain("How the study");
    expect(items[2]!.find("button").exists()).toBe(false);
  });

  it("shows a pie of the top 10 statuses with the rest and none", async () => {
    const wrapper = mountChart(["status"]);
    await flushPromises();
    const slices = wrapper
      .findAll("g.pie-group")
      .map((group) => group.attributes("data-group"));
    expect(slices).toHaveLength(12);
    expect(slices).toContain("Other groups");
    expect(slices).toContain("none");
    expect(wrapper.text()).toContain("Total: 60");
  });

  it("toggles to the table and opens the query log with the queries sent", async () => {
    const wrapper = mountChart(["status"], { view: "table" });
    await flushPromises();
    const rows = wrapper.findAll("tbody tr").map((tr) => tr.text());
    expect(rows[0]).toContain("Active");
    expect(rows[0]).toContain("12");
    await wrapper
      .findAll("button")
      .find((b) => b.text() === "Show query")!
      .trigger("click");
    const sent = wrapper.findAll("[data-query]").map((pre) => pre.text());
    expect(sent).toContain("{Collections_cube{_count}}");
    expect(wrapper.find("[data-response]").text()).toContain('"_count": 60');
  });

  it("shows a pivot table of design by countries, with a second row level through subpopulations", async () => {
    const paths = await loadSamplePaths("Collections");
    const panel: PivotPanel = {
      id: "p2",
      kind: "pivot",
      layout: { height: "full", width: 2 },
      rows: [dimension("design"), dimension("subpopulations", "status")],
      columns: dimension("countries"),
      order: "count",
      selected: { rows: [], columns: [] },
    };
    const wrapper = track(
      mount(CubePivotPanel, {
        props: {
          root: "Collections",
          panel,
          query: sampleQuery,
          resolve,
          paths,
        },
        attachTo: document.body,
      })
    );
    await flushPromises();
    expect(wrapper.text()).toContain("Total: 60");
    const rows = wrapper.findAll("tbody tr");
    const cohort = rows.findIndex((tr) =>
      tr.find("th").text().includes("Cohort")
    );
    const span = Number(rows[cohort]!.find("th").attributes("rowspan"));
    const total = rows[cohort + span - 1]!;
    expect(total.find("th").text()).toBe("Total");
    expect(total.findAll("td").at(-1)!.text()).toBe("24");
    expect(
      total
        .findAll("td")
        .map((td) => td.text())
        .join(" ")
    ).not.toMatch(/collection|·/);
    expect(wrapper.findAll("tbody tr").length).toBeGreaterThan(6);
  });
});

describe("sample paths", () => {
  it("lists only the dimensions of each root, as sorted breadcrumbs", async () => {
    const labels = (paths: { label: string }[]) =>
      paths.map((entry) => entry.label);
    expect(labels(await loadSamplePaths("Collections"))).toEqual([
      "Countries",
      "Design",
      "Status",
      "Subpopulations › Countries",
      "Subpopulations › Status",
    ]);
    expect(labels(await loadSamplePaths("Subpopulations"))).toEqual([
      "Countries",
      "Status",
    ]);
  });
});
