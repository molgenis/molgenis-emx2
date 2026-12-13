import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import CubePanel from "../../../../app/components/cube/CubePanel.vue";
import type { ICubePanel, ICubeRow } from "../../../../types/cube";
import { columnsOf, dimension } from "../../utils/cube/fixtures";

type ChartPanel = Extract<ICubePanel, { kind: "chart" }>;
type QueryFn = (query: string, signal: AbortSignal) => Promise<unknown>;

const chartPanel = (over: Partial<ChartPanel> = {}): ChartPanel => ({
  id: "p1",
  kind: "chart",
  dimension: dimension("status"),
  view: "chart",
  drill: [],
  selected: [],
  ...over,
});

const rows = (field: string, counts: Record<string, number>): ICubeRow[] =>
  Object.entries(counts).map(([name, count]) => ({
    _count: count,
    [field]: { name },
  }));

const named = (prefix: string, counts: number[]) =>
  Object.fromEntries(counts.map((count, i) => [`${prefix}${i + 1}`, count]));

const pageOne = named("Status ", [30, 25, 20, 15, 10, 8, 6, 4, 2, 1]);
const pageTwo = named("More ", [9, 3]);

interface IFakeCube {
  total: number;
  withValue?: number;
  field?: string;
  pages: Record<string, number>[];
}

function fakeCube(cube: IFakeCube) {
  const sent: string[] = [];
  const query: QueryFn = async (text) => {
    sent.push(text);
    if (text.includes("orderby")) {
      const offset = Number(/offset:(\d+)/.exec(text)?.[1]);
      const page = cube.pages[offset / 10] ?? {};
      return { Collections_cube: rows(cube.field ?? "status", page) };
    }
    const count = text.includes("_is_null:false")
      ? cube.withValue ?? cube.total
      : cube.total;
    return { Collections_cube: [{ _count: count }] };
  };
  return { sent, query };
}

const statusCube = () =>
  fakeCube({
    total: 200,
    withValue: 180,
    pages: [pageOne, pageTwo],
  });

const countriesCube = () =>
  fakeCube({
    total: 100,
    field: "countries",
    pages: [
      named("Land ", [40, 30, 20, 15, 12, 10, 8, 6, 4, 3]),
      named("Extra ", [2, 1]),
    ],
  });

const mounted: VueWrapper[] = [];

function mountPanel(
  query: QueryFn,
  props: Record<string, unknown> = {},
  columnsKey = "status"
) {
  const wrapper = mount(CubePanel, {
    props: {
      panel: chartPanel(),
      query,
      columns: [columnsOf[columnsKey]!],
      ...props,
    },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  return wrapper;
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
});

const sliceNames = (wrapper: VueWrapper) =>
  wrapper.findAll("g.pie-group").map((group) => group.attributes("data-group"));

const barNames = (wrapper: VueWrapper) =>
  wrapper.findAll("g.rect-group").map((group) => group.attributes("data-x"));

describe("total", () => {
  it("shows the root total", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    expect(wrapper.text()).toContain("Total: 200");
  });

  it("shows 0 when the cube returns no groups", async () => {
    const query: QueryFn = async () => ({ Collections_cube: [] });
    const wrapper = mountPanel(query);
    await flushPromises();
    expect(wrapper.text()).toContain("Total: 0");
    expect(sliceNames(wrapper)).toEqual([]);
  });
});

describe("chart choice", () => {
  it("draws a pie of the top 10, the rest and none for a dimension that splits the roots", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    expect(sliceNames(wrapper)).toEqual([
      ...Object.keys(pageOne),
      "rest",
      "none",
    ]);
    const values = Object.fromEntries(
      wrapper
        .findAll("g.pie-group")
        .map((g) => [g.attributes("data-group"), g.attributes("data-value")])
    );
    expect(values).toMatchObject({ rest: "59", none: "20", "Status 1": "30" });
    expect(barNames(wrapper)).toEqual([]);
  });

  it("draws horizontal bars for a dimension whose groups overlap", async () => {
    const wrapper = mountPanel(
      countriesCube().query,
      { panel: chartPanel({ dimension: dimension("countries") }) },
      "countries"
    );
    await flushPromises();
    expect(barNames(wrapper)).toHaveLength(10);
    expect(sliceNames(wrapper)).toEqual([]);
  });
});

describe("rest and back", () => {
  it("a click on the rest asks for the next page", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    await wrapper.find('g[data-group="rest"] path').trigger("click");
    expect(wrapper.emitted("update:offset")).toEqual([[10]]);
    expect(wrapper.emitted("update:panel")).toBeUndefined();
  });

  it("shows the next 10 with a rest net of every page seen, and back returns", async () => {
    const wrapper = mountPanel(statusCube().query, { offset: 10 });
    await flushPromises();
    expect(sliceNames(wrapper)).toEqual(["More 1", "More 2", "rest", "none"]);
    expect(wrapper.find('g[data-group="rest"]').attributes("data-value")).toBe(
      "47"
    );
    const back = wrapper.findAll("button").find((b) => b.text() === "Back");
    await back!.trigger("click");
    expect(wrapper.emitted("update:offset")).toEqual([[0]]);
  });

  it("has no back on the first page", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    expect(wrapper.findAll("button").map((b) => b.text())).not.toContain(
      "Back"
    );
  });
});

describe("overlap", () => {
  const overlapPanel = () => chartPanel({ dimension: dimension("countries") });

  it("offers show more and the note that fractions can pass 100%", async () => {
    const wrapper = mountPanel(
      countriesCube().query,
      { panel: overlapPanel() },
      "countries"
    );
    await flushPromises();
    expect(wrapper.text()).toContain(
      "A record can be in more than one group, so the fractions can add up to more than 100%."
    );
    const more = wrapper
      .findAll("button")
      .find((b) => b.text() === "Show more");
    await more!.trigger("click");
    expect(wrapper.emitted("update:offset")).toEqual([[10]]);
  });

  it("keeps the earlier groups when it shows more", async () => {
    const wrapper = mountPanel(
      countriesCube().query,
      { panel: overlapPanel(), offset: 10 },
      "countries"
    );
    await flushPromises();
    expect(barNames(wrapper)).toHaveLength(12);
    expect(wrapper.findAll("button").map((b) => b.text())).not.toContain(
      "Show more"
    );
  });

  it("a dimension that splits the roots has neither the note nor show more", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    expect(wrapper.text()).not.toContain("more than 100%");
    expect(wrapper.findAll("button").map((b) => b.text())).not.toContain(
      "Show more"
    );
  });
});

describe("table view", () => {
  it("toggles to the table", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    const toggle = wrapper
      .findAll("button")
      .find((b) => b.text() === "Show table");
    await toggle!.trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [chartPanel({ view: "table" })],
    ]);
  });

  it("lists the same groups and counts instead of the chart", async () => {
    const wrapper = mountPanel(statusCube().query, {
      panel: chartPanel({ view: "table" }),
    });
    await flushPromises();
    const cells = wrapper
      .findAll("tbody tr")
      .map((tr) => tr.findAll("td").map((td) => td.text()));
    expect(cells).toHaveLength(12);
    expect(cells[0]!.slice(0, 2)).toEqual(["Status 1", "30"]);
    expect(cells.slice(-2).map((c) => c.slice(0, 2))).toEqual([
      ["rest", "59"],
      ["none", "20"],
    ]);
    expect(wrapper.find("svg").exists()).toBe(false);
    const toggle = wrapper
      .findAll("button")
      .find((b) => b.text() === "Show chart");
    await toggle!.trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([[chartPanel()]]);
  });
});

describe("selection", () => {
  it("a click on a slice selects its group, and a second click removes it", async () => {
    const wrapper = mountPanel(statusCube().query, {
      panel: chartPanel({ selected: ["Status 2"] }),
    });
    await flushPromises();
    await wrapper.find('g[data-group="Status 1"] path').trigger("click");
    await wrapper.find('g[data-group="Status 2"] path').trigger("click");
    await wrapper.find('g[data-group="none"] path').trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [chartPanel({ selected: ["Status 2", "Status 1"] })],
      [chartPanel({ selected: [] })],
      [chartPanel({ selected: ["Status 2", null] })],
    ]);
  });

  it("a click on a bar selects its group", async () => {
    const panel = chartPanel({ dimension: dimension("countries") });
    const wrapper = mountPanel(countriesCube().query, { panel }, "countries");
    await flushPromises();
    await wrapper.find('g.rect-group[data-x="Land 2"] rect').trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [{ ...panel, selected: ["Land 2"] }],
    ]);
  });

  it("marks the selected groups in the table", async () => {
    const wrapper = mountPanel(statusCube().query, {
      panel: chartPanel({ view: "table", selected: ["Status 2"] }),
    });
    await flushPromises();
    const pressed = wrapper
      .findAll("tbody button")
      .filter((b) => b.attributes("aria-pressed") === "true")
      .map((b) => b.text());
    expect(pressed).toEqual(["Status 2"]);
    await wrapper
      .findAll("tbody button")
      .find((b) => b.text() === "Status 1")!
      .trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [chartPanel({ view: "table", selected: ["Status 2", "Status 1"] })],
    ]);
  });
});

describe("show query", () => {
  it("lists the queries sent and their raw responses", async () => {
    const cube = statusCube();
    const wrapper = mountPanel(cube.query);
    await flushPromises();
    const toggle = wrapper
      .findAll("button")
      .find((b) => b.text() === "Show query")!;
    expect(toggle.attributes("aria-expanded")).toBe("false");
    expect(wrapper.find("pre").exists()).toBe(false);
    await toggle.trigger("click");
    expect(toggle.attributes("aria-expanded")).toBe("true");
    const shown = wrapper.findAll("[data-query]").map((e) => e.text());
    expect(shown.sort()).toEqual([...cube.sent].sort());
    expect(cube.sent.length).toBeGreaterThanOrEqual(3);
    const responses = wrapper.findAll("[data-response]").map((e) => e.text());
    expect(responses).toContain(
      JSON.stringify({ Collections_cube: [{ _count: 200 }] }, null, 2)
    );
    expect(wrapper.findAll("button").map((b) => b.text())).toContain("Copy");
  });
});

describe("errors", () => {
  it("shows the backend message in this panel only", async () => {
    const failing: QueryFn = async () => {
      throw new Error("Query timed out after 10 s");
    };
    const failed = mountPanel(failing);
    const healthy = mountPanel(statusCube().query);
    await flushPromises();
    expect(failed.find('[role="alert"]').text()).toContain(
      "Query timed out after 10 s"
    );
    expect(healthy.find('[role="alert"]').exists()).toBe(false);
    expect(healthy.text()).toContain("Total: 200");
  });
});

describe("cancelling", () => {
  function deferredQuery() {
    const calls: {
      query: string;
      signal: AbortSignal;
      resolve: (value: unknown) => void;
    }[] = [];
    const query: QueryFn = (text, signal) =>
      new Promise((resolve) => {
        calls.push({ query: text, signal, resolve });
      });
    return { calls, query };
  }

  it("aborts the queries in flight when the filter changes and drops their late response", async () => {
    const { calls, query } = deferredQuery();
    const wrapper = mountPanel(query, {
      panel: chartPanel({ view: "table" }),
      filter: { design: { name: { equals: "Cohort" } } },
    });
    await flushPromises();
    const first = [...calls];
    expect(first.length).toBeGreaterThan(0);
    await wrapper.setProps({
      filter: { design: { name: { equals: "Registry" } } },
    });
    await flushPromises();
    expect(first.every((call) => call.signal.aborted)).toBe(true);
    const second = calls.slice(first.length);
    expect(second.length).toBe(first.length);
    expect(second.every((call) => !call.signal.aborted)).toBe(true);
    expect(second[0]!.query).toContain("Registry");

    for (const call of second) {
      call.resolve({ Collections_cube: [{ _count: 7 }] });
    }
    await flushPromises();
    for (const call of first) {
      call.resolve({ Collections_cube: [{ _count: 999 }] });
    }
    await flushPromises();
    expect(wrapper.text()).toContain("Total: 7");
    expect(wrapper.text()).not.toContain("999");
  });

  it("shows no error for a query it aborted itself", async () => {
    const query: QueryFn = (_text, signal) =>
      new Promise((_resolve, reject) => {
        signal.addEventListener("abort", () =>
          reject(new DOMException("aborted", "AbortError"))
        );
      });
    const wrapper = mountPanel(query);
    await flushPromises();
    await wrapper.setProps({ filter: { design: { name: { equals: "X" } } } });
    await flushPromises();
    expect(wrapper.find('[role="alert"]').exists()).toBe(false);
  });
});

describe("dates", () => {
  const year = (y: number, count: number): ICubeRow => ({
    _count: count,
    collectionStartActual: { from: `${y}-01-01`, to: `${y}-12-31` },
  });
  const datePanel = chartPanel({
    dimension: dimension("collectionStartActual"),
  });

  function dateCube() {
    const sent: string[] = [];
    const query: QueryFn = async (text) => {
      sent.push(text);
      if (!text.includes("from to")) {
        return { Collections_cube: [{ _count: 30 }] };
      }
      return {
        Collections_cube: [
          year(2001, 5),
          year(2002, 7),
          year(2003, 9),
          { _count: 2, collectionStartActual: null },
        ],
      };
    };
    return { sent, query };
  }

  it("draws every year in value order as horizontal bars with no rest", async () => {
    const cube = dateCube();
    const wrapper = mountPanel(
      cube.query,
      { panel: datePanel },
      "collectionStartActual"
    );
    await flushPromises();
    expect(barNames(wrapper)).toEqual(["2001", "2002", "2003", "none"]);
    expect(sliceNames(wrapper)).toEqual([]);
    const buttons = wrapper.findAll("button").map((b) => b.text());
    expect(buttons).not.toContain("Show more");
    expect(buttons).not.toContain("Back");
    expect(cube.sent.some((text) => text.includes("limit"))).toBe(false);
  });

  it("a click on a year selects it", async () => {
    const wrapper = mountPanel(
      dateCube().query,
      { panel: datePanel },
      "collectionStartActual"
    );
    await flushPromises();
    await wrapper.find('g.rect-group[data-x="2002"] rect').trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [{ ...datePanel, selected: ["2002"] }],
    ]);
  });
});
