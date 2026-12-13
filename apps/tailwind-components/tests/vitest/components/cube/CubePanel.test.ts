import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import CubePanel from "../../../../app/components/cube/CubePanel.vue";
import { categoricalColors, mutedColor } from "../../../../app/utils/viz";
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

const named = (prefix: string, counts: number[]) =>
  counts.map((count, i) => [`${prefix}${i + 1}`, count] as const);

const toRows = (
  field: string,
  groups: (readonly [string, number])[]
): ICubeRow[] =>
  groups.map(([name, count]) => ({ _count: count, [field]: { name } }));

const statusPages = [
  named("Status ", [20, 10, 8, 6, 5, 4, 3, 2, 2, 2]),
  named("More ", [2, 2, 2, 2, 1, 1, 1, 1, 1, 1]),
];
const countriesPages = [
  named("Land ", [40, 30, 20, 15, 12, 10, 8, 6, 4, 3]),
  named("Extra ", [2, 1]),
];

interface IFakeCube {
  total: number;
  withValue: number;
  field: string;
  pages: (readonly [string, number])[][];
}

function fakeCube(cube: IFakeCube) {
  const sent: string[] = [];
  const query: QueryFn = async (text) => {
    sent.push(text);
    if (text.includes("orderby")) {
      const offset = Number(/offset:(\d+)/.exec(text)?.[1]);
      return {
        Collections_cube: toRows(cube.field, cube.pages[offset / 10] ?? []),
      };
    }
    const count = text.includes("_is_null:false") ? cube.withValue : cube.total;
    return { Collections_cube: [{ _count: count }] };
  };
  return { sent, query };
}

const statusCube = () =>
  fakeCube({ total: 100, withValue: 90, field: "status", pages: statusPages });

const countriesCube = () =>
  fakeCube({
    total: 100,
    withValue: 80,
    field: "countries",
    pages: countriesPages,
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

const buttons = (wrapper: VueWrapper) =>
  wrapper.findAll("button").map((b) => b.text());

const button = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((b) => b.text() === label)!;

const countriesPanel = () => chartPanel({ dimension: dimension("countries") });

describe("total", () => {
  it("shows the root total", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    expect(wrapper.text()).toContain("Total: 100");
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
      ...statusPages[0]!.map(([name]) => name),
      "Other groups",
      "none",
    ]);
    const values = Object.fromEntries(
      wrapper
        .findAll("g.pie-group")
        .map((g) => [g.attributes("data-group"), g.attributes("data-value")])
    );
    expect(values).toMatchObject({
      "Other groups": "28",
      none: "10",
      "Status 1": "20",
    });
    expect(barNames(wrapper)).toEqual([]);
  });

  it("draws horizontal bars, with none, for a dimension whose groups overlap", async () => {
    const wrapper = mountPanel(
      countriesCube().query,
      { panel: countriesPanel() },
      "countries"
    );
    await flushPromises();
    expect(barNames(wrapper)).toHaveLength(11);
    expect(barNames(wrapper).at(-1)).toBe("none");
    expect(sliceNames(wrapper)).toEqual([]);
  });
});

describe("rest and back", () => {
  it("a click on the rest asks for the next page", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    await wrapper.find('g[data-group="Other groups"] path').trigger("click");
    expect(wrapper.emitted("update:offset")).toEqual([[10]]);
    expect(wrapper.emitted("update:panel")).toBeUndefined();
  });

  it("a rest page zooms in: the next 10 and the remaining rest, without none, within the rest it came from", async () => {
    const wrapper = mountPanel(statusCube().query, { offset: 10 });
    await flushPromises();
    expect(sliceNames(wrapper)).toEqual([
      ...statusPages[1]!.map(([name]) => name),
      "Other groups",
    ]);
    expect(
      wrapper.find('g[data-group="Other groups"]').attributes("data-value")
    ).toBe("14");
    expect(wrapper.text()).toContain("Within the other 28 of 100");
    await button(wrapper, "Back").trigger("click");
    expect(wrapper.emitted("update:offset")).toEqual([[0]]);
  });

  it("has no back and no zoom caption on the first page", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    expect(buttons(wrapper)).not.toContain("Back");
    expect(wrapper.text()).not.toContain("Within the other");
  });

  it("offers no rest after a short last page", async () => {
    const cube = fakeCube({
      total: 100,
      withValue: 90,
      field: "status",
      pages: [statusPages[0]!, statusPages[1]!.slice(0, 3)],
    });
    const wrapper = mountPanel(cube.query, { offset: 10 });
    await flushPromises();
    expect(sliceNames(wrapper)).toEqual(["More 1", "More 2", "More 3"]);
  });

  it("ignores paging clicks while the next page loads and pages from the page in view", async () => {
    const pending: QueryFn = (text) =>
      text.includes("offset:10")
        ? new Promise(() => {})
        : statusCube().query(text, new AbortController().signal);
    const wrapper = mountPanel(pending);
    await flushPromises();
    await wrapper.setProps({ offset: 10 });
    await wrapper.find('g[data-group="Other groups"] path').trigger("click");
    expect(wrapper.emitted("update:offset")).toBeUndefined();
  });

  it("asks only for the new page and keeps the earlier ones", async () => {
    const cube = statusCube();
    const wrapper = mountPanel(cube.query);
    await flushPromises();
    const before = cube.sent.length;
    expect(before).toBe(3);
    await wrapper.setProps({ offset: 10 });
    await flushPromises();
    const added = cube.sent.slice(before);
    expect(added).toHaveLength(3);
    expect(added.filter((text) => text.includes("orderby"))).toEqual([
      expect.stringContaining("offset:10"),
    ]);
    await wrapper.setProps({ offset: 0 });
    await flushPromises();
    expect(
      cube.sent.slice(before + 3).filter((text) => text.includes("orderby"))
    ).toEqual([]);
  });

  it("goes back to the first page when the filter changes", async () => {
    const cube = statusCube();
    const wrapper = mountPanel(cube.query, { offset: 10 });
    await flushPromises();
    const before = cube.sent.length;
    await wrapper.setProps({ filter: { design: { name: { equals: "X" } } } });
    await flushPromises();
    expect(wrapper.emitted("update:offset")).toEqual([[0]]);
    const added = cube.sent.slice(before).filter((t) => t.includes("orderby"));
    expect(added).toHaveLength(1);
    expect(added[0]).toContain("offset:0");
  });
});

describe("overlap", () => {
  it("offers show more and the note that shares can pass 100%", async () => {
    const wrapper = mountPanel(
      countriesCube().query,
      { panel: countriesPanel() },
      "countries"
    );
    await flushPromises();
    expect(wrapper.text()).toContain(
      "A record can be in more than one group, so the shares can add up to more than 100%."
    );
    await button(wrapper, "Show more").trigger("click");
    expect(wrapper.emitted("update:offset")).toEqual([[10]]);
  });

  it("keeps the earlier groups when it shows more, and stops after a short page", async () => {
    const wrapper = mountPanel(
      countriesCube().query,
      { panel: countriesPanel(), offset: 10 },
      "countries"
    );
    await flushPromises();
    expect(barNames(wrapper)).toHaveLength(13);
    expect(buttons(wrapper)).not.toContain("Show more");
    expect(buttons(wrapper)).not.toContain("Back");
  });

  it("a dimension that splits the roots has neither the note nor show more", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    expect(wrapper.text()).not.toContain("more than 100%");
    expect(buttons(wrapper)).not.toContain("Show more");
  });
});

describe("a list above the leaf", () => {
  const real = Array.from({ length: 25 }, (_, i) => ({
    _count: 100 - i,
    subpopulations: { countries: { name: `Land ${i + 1}` } },
  }));

  function nestedCube() {
    const query: QueryFn = async (text) => {
      if (!text.includes("orderby")) {
        return { Collections_cube: [{ _count: 100 }] };
      }
      const limit = Number(/limit:(\d+)/.exec(text)?.[1]);
      const rows = [
        ...real.slice(0, 3),
        { _count: 99, subpopulations: null },
        ...real.slice(3),
      ];
      return { Collections_cube: rows.slice(0, limit) };
    };
    return query;
  }

  const nestedPanel = () =>
    chartPanel({ dimension: dimension("subpopulations", "countries") });

  const mountColumns = () => [columnsOf.subpopulations!, columnsOf.countries!];

  it("drops the null group and keeps exactly 10 real groups per page", async () => {
    const wrapper = mount(CubePanel, {
      props: {
        panel: nestedPanel(),
        query: nestedCube(),
        columns: mountColumns(),
      },
      attachTo: document.body,
    });
    mounted.push(wrapper);
    await flushPromises();
    expect(barNames(wrapper)).toEqual(
      real.slice(0, 10).map((_, i) => `Land ${i + 1}`)
    );
  });

  it("slices the second page from the cumulative answer", async () => {
    const wrapper = mount(CubePanel, {
      props: {
        panel: nestedPanel(),
        query: nestedCube(),
        columns: mountColumns(),
        offset: 10,
      },
      attachTo: document.body,
    });
    mounted.push(wrapper);
    await flushPromises();
    expect(barNames(wrapper)).toEqual(
      real.slice(0, 20).map((_, i) => `Land ${i + 1}`)
    );
  });
});

describe("table view", () => {
  it("toggles to the table", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    await button(wrapper, "Show table").trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [chartPanel({ view: "table" })],
    ]);
  });

  it("lists the same groups, counts and shares of the total instead of the chart", async () => {
    const wrapper = mountPanel(statusCube().query, {
      panel: chartPanel({ view: "table" }),
    });
    await flushPromises();
    const cells = wrapper
      .findAll("tbody tr")
      .map((tr) => tr.findAll("td").map((td) => td.text()));
    expect(cells).toHaveLength(12);
    expect(cells[0]).toEqual(["Status 1", "20", "20.0%"]);
    expect(cells.slice(-2)).toEqual([
      ["Other groups", "28", "28.0%"],
      ["none", "10", "10.0%"],
    ]);
    expect(wrapper.find("svg").exists()).toBe(false);
    await button(wrapper, "Show chart").trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([[chartPanel()]]);
  });

  it("on a rest page the share follows the rest it came from", async () => {
    const wrapper = mountPanel(statusCube().query, {
      panel: chartPanel({ view: "table" }),
      offset: 10,
    });
    await flushPromises();
    const cells = wrapper
      .findAll("tbody tr")
      .map((tr) => tr.findAll("td").map((td) => td.text()));
    expect(cells[0]).toEqual(["More 1", "2", "7.1%"]);
    expect(cells.at(-1)).toEqual(["Other groups", "14", "50.0%"]);
  });

  it("reads each heading once, in either view", async () => {
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    expect(wrapper.findAll("h3")).toHaveLength(1);
    await wrapper.setProps({ panel: chartPanel({ view: "table" }) });
    expect(wrapper.findAll("h3")).toHaveLength(1);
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
    const panel = countriesPanel();
    const wrapper = mountPanel(countriesCube().query, { panel }, "countries");
    await flushPromises();
    await wrapper.find('g.rect-group[data-x="Land 2"] rect').trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [{ ...panel, selected: ["Land 2"] }],
    ]);
  });

  it("highlights the selection: the selected slice keeps its colour, the others go muted, and the text names it", async () => {
    const wrapper = mountPanel(statusCube().query, {
      panel: chartPanel({ selected: ["Status 2"] }),
    });
    await flushPromises();
    const fills = Object.fromEntries(
      wrapper
        .findAll("g.pie-group")
        .map((g) => [
          g.attributes("data-group"),
          g.find("path").attributes("fill"),
        ])
    );
    expect(fills["Status 2"]).toBe(categoricalColors[1]);
    expect(
      Object.entries(fills)
        .filter(([key]) => key !== "Status 2")
        .every(([, fill]) => fill === mutedColor)
    ).toBe(true);
    expect(wrapper.text()).toContain("Selected: Status 2");
  });

  it("highlights the selected bar the same way", async () => {
    const wrapper = mountPanel(
      countriesCube().query,
      { panel: { ...countriesPanel(), selected: ["Land 2"] } },
      "countries"
    );
    await flushPromises();
    const fills = Object.fromEntries(
      wrapper
        .findAll("g.rect-group")
        .map((g) => [g.attributes("data-x"), g.find("rect").attributes("fill")])
    );
    expect(fills["Land 2"]).not.toBe(mutedColor);
    expect(fills["Land 1"]).toBe(mutedColor);
  });

  it("keeps a group's colour when the filter reorders the counts", async () => {
    const swapped = (text: string, signal: AbortSignal) =>
      statusCube()
        .query(text, signal)
        .then((response) => {
          const rows = Reflect.get(response as object, "Collections_cube");
          if (text.includes("orderby")) rows.reverse();
          return response;
        });
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    const fillOf = () =>
      wrapper.find('g[data-group="Status 1"] path').attributes("fill");
    const before = fillOf();
    await wrapper.setProps({
      query: swapped,
      filter: { design: { name: { equals: "X" } } },
    });
    await flushPromises();
    expect(fillOf()).toBe(before);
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

  it("the rest row in the table pages instead of selecting, even when a group has the rest's name", async () => {
    const clash = fakeCube({
      total: 100,
      withValue: 100,
      field: "status",
      pages: [[["Other groups", 30], ...statusPages[0]!.slice(0, 9)]],
    });
    const wrapper = mountPanel(clash.query, {
      panel: chartPanel({ view: "table" }),
    });
    await flushPromises();
    const labels = wrapper.findAll("tbody button").map((b) => b.text());
    expect(labels).toContain("Other groups (2)");
    await button(wrapper, "Other groups (2)").trigger("click");
    expect(wrapper.emitted("update:offset")).toEqual([[10]]);
    await button(wrapper, "Other groups").trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [chartPanel({ view: "table", selected: ["Other groups"] })],
    ]);
  });
});

describe("show query", () => {
  it("lists the queries sent and their raw responses", async () => {
    const cube = statusCube();
    const wrapper = mountPanel(cube.query);
    await flushPromises();
    const toggle = button(wrapper, "Show query");
    expect(toggle.attributes("aria-expanded")).toBe("false");
    const region = wrapper.find(`#${toggle.attributes("aria-controls")}`);
    expect(region.exists()).toBe(true);
    expect(region.isVisible()).toBe(false);
    await toggle.trigger("click");
    expect(toggle.attributes("aria-expanded")).toBe("true");
    expect(region.isVisible()).toBe(true);
    const shown = wrapper.findAll("[data-query]").map((e) => e.text());
    expect(shown.sort()).toEqual([...cube.sent].sort());
    expect(cube.sent).toHaveLength(3);
    const responses = wrapper.findAll("[data-response]").map((e) => e.text());
    expect(responses).toContain(
      JSON.stringify({ Collections_cube: [{ _count: 100 }] }, null, 2)
    );
    expect(buttons(wrapper)).toContain("Copy");
  });

  it("clears Copied when new queries replace the log", async () => {
    const written: string[] = [];
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText: async (text: string) => written.push(text) },
      configurable: true,
    });
    const wrapper = mountPanel(statusCube().query);
    await flushPromises();
    await button(wrapper, "Show query").trigger("click");
    await button(wrapper, "Copy").trigger("click");
    await flushPromises();
    expect(wrapper.find('[role="status"]').text()).toBe("Copied");
    expect(written).toHaveLength(1);
    await wrapper.setProps({ filter: { design: { name: { equals: "X" } } } });
    await flushPromises();
    expect(wrapper.find('[role="status"]').text()).toBe("");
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
    expect(healthy.text()).toContain("Total: 100");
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

  it("draws every year as horizontal bars with no rest", async () => {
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
