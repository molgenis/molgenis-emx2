import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import DashboardPivotPanel from "../../../../app/components/dashboard/DashboardPivotPanel.vue";
import {
  loadSamplePaths,
  sampleQuery,
} from "../../../../app/utils/dashboard/sampleGroupBy";
import type { IDashboardPanel } from "../../../../types/dashboard";
import { dimension, resolve } from "../../utils/dashboard/fixtures";

type PivotPanel = Extract<IDashboardPanel, { kind: "pivot" }>;
type QueryFn = (query: string, signal: AbortSignal) => Promise<unknown>;
type Groups = [string, number][];

const pivotPanel = (over: Partial<PivotPanel> = {}): PivotPanel => ({
  id: "p1",
  kind: "pivot",
  layout: { height: 4, width: 2 },
  rows: [dimension("design")],
  columns: dimension("countries"),
  order: "count",
  selected: { rows: [], columns: [] },
  ...over,
});

const paths = await loadSamplePaths("Collections");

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

function fakeGroupBy(over: IFake = {}) {
  const sent: string[] = [];
  const designList = over.designs ?? designs;
  const countryList = over.countries ?? countries;
  const query: QueryFn = async (asked) => {
    sent.push(asked);
    const text = asked.replaceAll("label:ASC,", "");
    const groupBy = (rows: unknown[]) => ({ Collections_groupBy: rows });
    const named = (field: string, [name, count]: [string, number]) => ({
      _count: count,
      [field]: { name },
    });
    if (text.includes("orderby")) {
      if (text.includes("{status:{name:ASC}}")) {
        return groupBy(window(statuses, text).map((g) => named("status", g)));
      }
      if (text.includes("{countries:{name:ASC}}")) {
        return groupBy(
          window(countryList, text).map((g) => named("countries", g))
        );
      }
      return groupBy(window(designList, text).map((g) => named("design", g)));
    }
    if (text.endsWith("{_count}}")) {
      const total = over.total ?? 100;
      if (!text.includes("_is_null:false")) return groupBy([{ _count: total }]);
      if (text.includes("status:{_is_null:false}"))
        return groupBy([{ _count: 28 }]);
      if (text.includes("design:{_is_null:false}")) {
        return groupBy([{ _count: over.withValueDesign ?? 90 }]);
      }
      return groupBy([{ _count: over.withValueCountry ?? 80 }]);
    }
    if (text.includes("_count design{name label}")) {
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
        return groupBy([
          ...over.designs.flatMap(([name, count]) => [
            cell(name, "NL", Math.ceil(count / 2)),
            cell(name, "DE", Math.floor(count / 2)),
          ]),
          cell(null, "NL", 3),
          cell(null, "DE", 2),
        ]);
      }
      return groupBy([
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
    if (text.includes("_count status{name label}")) {
      const cell = (status: string, n: number) => ({
        _count: n,
        status: { name: status },
        countries: { name: "NL" },
      });
      return groupBy([cell("S1", 6), cell("S2", 2)]);
    }
    return groupBy([{ _count: 10, countries: { name: "NL" } }]);
  };
  return { sent, query };
}

const headName = (th: {
  find: (s: string) => { exists: () => boolean; text: () => string };
  text: () => string;
}) => (th.find("span").exists() ? th.find("span").text() : th.text());

const mounted: VueWrapper[] = [];

function mountPanel(
  query: QueryFn,
  props: Record<string, unknown> = {},
  slots: Record<string, string> = {}
) {
  const wrapper = mount(DashboardPivotPanel, {
    slots,
    props: {
      root: "Collections",
      panel: pivotPanel(),
      query,
      resolve,
      ...props,
    },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  return wrapper;
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const grid = (wrapper: VueWrapper) =>
  wrapper.findAll("tbody tr").map((tr) => {
    const label = tr.find("th button[aria-pressed]");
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

const zoomRows = async (wrapper: VueWrapper) => {
  await wrapper.find("tbody button[data-zoom]").trigger("click");
  await flushPromises();
};

const pagedTo = (sent: string[], field: string, offset: number) =>
  sent.some(
    (text) =>
      text.includes(`{${field}:{name:ASC}}`) &&
      text.includes(`offset:${offset}`)
  );

describe("top level", () => {
  it("scrolls inside a focusable region named after the panel, so a keyboard user can reach it", async () => {
    const wrapper = mountPanel(fakeGroupBy().query);
    await flushPromises();
    const region = wrapper.find('[role="region"]');
    expect(region.attributes("tabindex")).toBe("0");
    expect(region.attributes("aria-label")).toMatch(/, content$/);
    expect(region.find("table").exists()).toBe(true);
  });

  it("lets a long title wrap onto more lines instead of cutting it", async () => {
    const wrapper = mountPanel(fakeGroupBy().query);
    await flushPromises();
    expect(wrapper.get("h3").classes()).not.toContain("truncate");
  });

  it("shows the top 10 of the rows and columns, none on both axes, and the totals", async () => {
    const wrapper = mountPanel(fakeGroupBy().query);
    await flushPromises();
    expect(wrapper.findAll("thead tr:last-child th").map(headName)).toEqual([
      "design",
      "NL",
      "DE",
      "<empty>",
      "Total",
    ]);
    expect(grid(wrapper)).toEqual([
      ["A", "25", "5", "10", "40"],
      ["B", "10", "–", "8", "30"],
      ["C", "10", "10", "2", "20"],
      ["<empty>", "5", "5", "–", "10"],
      ["Total (groups overlap)", "50", "20", "20", "100"],
    ]);
    expect(wrapper.text()).not.toContain("Rows within");
  });

  it("loads again from Try again in the error", async () => {
    const groupBy = fakeGroupBy().query;
    let failing = true;
    const query: QueryFn = async (text, signal) => {
      if (failing) throw new Error("Query timed out after 10 s");
      return groupBy(text, signal);
    };
    const wrapper = mountPanel(query);
    await flushPromises();
    failing = false;
    await button(wrapper, "Try again").trigger("click");
    await flushPromises();
    expect(wrapper.find('[role="alert"]').exists()).toBe(false);
    expect(wrapper.text()).toContain("Total");
    expect(wrapper.text()).not.toContain("Total:");
  });

  it("loads again when the root changes", async () => {
    const groupBy = fakeGroupBy().query;
    const asked: string[] = [];
    const wrapper = mountPanel(async (text, signal) => {
      asked.push(text);
      return groupBy(text, signal);
    });
    await flushPromises();
    asked.length = 0;
    await wrapper.setProps({ root: "Subpopulations" });
    await flushPromises();
    expect(asked.length).toBeGreaterThan(0);
    expect(asked.every((text) => text.includes("Subpopulations_groupBy"))).toBe(
      true
    );
  });

  it("selects a row and a column from the label at once, and clears a selected one with a second click", async () => {
    const wrapper = mountPanel(fakeGroupBy().query);
    await flushPromises();
    await wrapper.find("tbody th button[aria-pressed]").trigger("click");
    await wrapper
      .find("thead tr:last-child th:nth-child(3) button")
      .trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ selected: { rows: ["A"], columns: [] } })],
      [pivotPanel({ selected: { rows: [], columns: ["DE"] } })],
    ]);
    await wrapper.setProps({
      panel: pivotPanel({ selected: { rows: ["A"], columns: [] } }),
    });
    await wrapper.find("tbody th button[aria-pressed]").trigger("click");
    expect(wrapper.emitted("update:panel")?.at(-1)).toEqual([
      pivotPanel({ selected: { rows: [], columns: [] } }),
    ]);
  });

  it("shows the row and the column with no value in italics, and no other label", async () => {
    const wrapper = mountPanel(fakeGroupBy().query);
    await flushPromises();
    const italic = wrapper
      .findAll("th button, th span")
      .filter((node) => node.classes().includes("italic"))
      .map((node) => node.text());
    expect(italic).toEqual(["<empty>", "<empty>"]);
  });

  it("marks the selected rows and columns, and none only when none is selected", async () => {
    const wrapper = mountPanel(fakeGroupBy().query, {
      panel: pivotPanel({ selected: { rows: ["B", null], columns: ["DE"] } }),
    });
    await flushPromises();
    expect(
      wrapper
        .findAll("button[aria-pressed]")
        .map(
          (button) => `${button.text()} ${button.attributes("aria-pressed")}`
        )
    ).toEqual([
      "NL false",
      "DE true",
      "<empty> false",
      "A false",
      "B true",
      "C false",
      "<empty> true",
    ]);
  });
});

describe("label order", () => {
  const labelGroupBy = () =>
    fakeGroupBy({
      designs: manyDesigns,
      total: 105,
      withValueDesign: 100,
      withValueCountry: 105,
    });
  const labelPanel = () => pivotPanel({ order: "label" });

  it("lists every group in label order with show more, no rest, none last", async () => {
    const { sent, query } = labelGroupBy();
    const wrapper = mountPanel(query, { panel: labelPanel() });
    await flushPromises();
    const names = () => grid(wrapper).map((row) => row[0]);
    expect(names()).toEqual([
      ...letters.slice(0, 10),
      "<empty>",
      "Total (groups overlap)",
    ]);
    expect(
      sent.some((text) =>
        text.includes("orderby:[{design:{label:ASC,name:ASC}}]")
      )
    ).toBe(true);
    expect(sent.some((text) => text.includes("_count:DESC"))).toBe(false);
    await button(wrapper, "Show more rows").trigger("click");
    await flushPromises();
    expect(names()).toEqual([...letters, "<empty>", "Total (groups overlap)"]);
    expect(wrapper.find("button[data-zoom]").exists()).toBe(false);
  });

  it("has no order control in its header: the order comes from the panel and is set in the panel settings", async () => {
    const wrapper = mountPanel(labelGroupBy().query);
    await flushPromises();
    expect(wrapper.find("[role=combobox], [role=option]").exists()).toBe(false);
    expect(
      [...wrapper.get("header").element.children].map((c) => c.tagName)
    ).toEqual(["H3"]);
  });
});

describe("paging into the rest", () => {
  const zoomGroupBy = () =>
    fakeGroupBy({
      designs: manyDesigns,
      total: 105,
      withValueDesign: 100,
      withValueCountry: 105,
    });

  it("shows the rest and none after the top 10, and asks for the next 10 from the rest row", async () => {
    const { sent, query } = zoomGroupBy();
    const wrapper = mountPanel(query);
    await flushPromises();
    const rows = grid(wrapper);
    expect(rows.slice(-3).map((row) => [row[0], row.at(-1)])).toEqual([
      ["Other groups", "2"],
      ["<empty>", "5"],
      ["Total (groups overlap)", "105"],
    ]);
    await zoomRows(wrapper);
    expect(pagedTo(sent, "design", 10)).toBe(true);
  });

  it("zooms in: the next 10 rows without the earlier groups and none, a caption, totals that sum what is shown, and the singular for 1", async () => {
    const { sent, query } = zoomGroupBy();
    const wrapper = mountPanel(query);
    await flushPromises();
    await zoomRows(wrapper);
    expect(grid(wrapper)).toEqual([
      ["K", "1", "–", "1"],
      ["L", "1", "–", "1"],
      ["Total (groups overlap)", "2", "–", "2"],
    ]);
    expect(wrapper.text()).toContain("Rows within the other 2 of 105");
    expect(
      sent.filter((text) => text.includes("{design:{name:ASC}}"))
    ).toHaveLength(2);
    await button(wrapper, "Back to previous rows").trigger("click");
    await flushPromises();
    expect(wrapper.text()).not.toContain("Rows within");
  });

  it("ignores a second click on the rest while the next page loads", async () => {
    const base = zoomGroupBy().query;
    const sent: string[] = [];
    const query: QueryFn = (text, signal) => {
      sent.push(text);
      return text.includes("{design:{name:ASC}}") && text.includes("offset:10")
        ? new Promise(() => {})
        : base(text, signal);
    };
    const wrapper = mountPanel(query);
    await flushPromises();
    await zoomRows(wrapper);
    await zoomRows(wrapper);
    expect(pagedTo(sent, "design", 10)).toBe(true);
    expect(pagedTo(sent, "design", 20)).toBe(false);
  });

  it("goes back to the first page of the rows and columns when the filter or a dimension changes", async () => {
    const eleven: Groups = Array.from(
      { length: 11 },
      (_, i) => [`C${i + 1}`, 20 - i] as [string, number]
    );
    const { sent, query } = fakeGroupBy({
      designs: manyDesigns,
      countries: eleven,
      total: 105,
      withValueDesign: 100,
    });
    const wrapper = mountPanel(query);
    await flushPromises();
    await zoomRows(wrapper);
    await button(wrapper, "Show more columns").trigger("click");
    await flushPromises();
    const paged = () =>
      pagedTo(sent, "design", 10) && pagedTo(sent, "countries", 10);
    expect(paged()).toBe(true);
    const restarts = async (props: Record<string, unknown>) => {
      const before = sent.length;
      await wrapper.setProps(props);
      await flushPromises();
      const pages = sent
        .slice(before)
        .filter((text) => text.includes("orderby"))
        .map((text) => /offset:(\d+)/.exec(text)?.[1]);
      expect(pages.length).toBeGreaterThan(0);
      expect(new Set(pages)).toEqual(new Set(["0"]));
    };
    await restarts({ filter: { status: { name: { equals: "X" } } } });
    await zoomRows(wrapper);
    await restarts({ panel: pivotPanel({ rows: [dimension("status")] }) });
    await restarts({
      panel: pivotPanel({ rows: [dimension("status")], order: "label" }),
    });
    expect(sent.some((t) => t.includes("{status:{label:ASC,name:ASC}}"))).toBe(
      true
    );
  });

  it("does not highlight the rest when none is selected", async () => {
    const wrapper = mountPanel(zoomGroupBy().query, {
      panel: pivotPanel({ selected: { rows: [null], columns: [] } }),
    });
    await flushPromises();
    const marked = wrapper.findAll("tbody th.bg-hover").map((th) => th.text());
    expect(marked).toHaveLength(1);
    expect(marked[0]).toContain("<empty>");
  });
});

describe("the overlap hint", () => {
  const countries: Groups = [
    ["NL", 20],
    ["FI", 19],
  ];
  const lastRowHead = (wrapper: VueWrapper) =>
    wrapper.findAll("tbody tr").at(-1)!.find("th");

  it("sits in the Total row when the groups overlap, replaces the separate note, and stays with the Total cell for a screen reader", async () => {
    const { query } = fakeGroupBy({ countries });
    const wrapper = mountPanel(query, {
      panel: pivotPanel({
        rows: [dimension("countries")],
        columns: undefined,
      }),
    });
    await flushPromises();
    expect(lastRowHead(wrapper).text()).toBe("Total (groups overlap)");
    expect(wrapper.text()).not.toContain("more than one group");
    expect(wrapper.text()).not.toContain("Total:");
  });

  it("is absent when the groups do not overlap", async () => {
    const wrapper = mountPanel(sampleQuery, {
      panel: pivotPanel({ rows: [dimension("design")], columns: undefined }),
    });
    await flushPromises();
    expect(lastRowHead(wrapper).text()).toBe("Total");
  });
});

describe("show more on an axis whose groups overlap", () => {
  const eleven: Groups = Array.from(
    { length: 11 },
    (_, i) => [`C${i + 1}`, 20 - i] as [string, number]
  );
  const table: [string, Partial<PivotPanel>, string][] = [
    ["columns", { columns: dimension("countries") }, "Show more columns"],
    [
      "rows",
      { rows: [dimension("countries")], columns: undefined },
      "Show more rows",
    ],
  ];
  it.each(table)("%s", async (_name, panel, label) => {
    const { sent, query } = fakeGroupBy({ countries: eleven });
    const wrapper = mountPanel(query, { panel: pivotPanel(panel) });
    await flushPromises();
    await button(wrapper, label).trigger("click");
    await flushPromises();
    expect(pagedTo(sent, "countries", 10)).toBe(true);
    expect(wrapper.text()).toContain("<empty>");
    expect(wrapper.text()).not.toContain("Other groups");
  });
});

describe("row levels", () => {
  const levels: PivotPanel["rows"] = [
    dimension("design"),
    dimension("subpopulations", "status"),
  ];

  async function mountSample(over: Partial<PivotPanel> = {}) {
    const sent: string[] = [];
    const query: QueryFn = async (text) => {
      sent.push(text);
      return sampleQuery(text);
    };
    const wrapper = mountPanel(query, {
      panel: pivotPanel({ rows: levels, columns: undefined, ...over }),
    });
    await flushPromises();
    return { sent, wrapper };
  }

  const countOf = async (filter: string) =>
    (
      (await sampleQuery(
        `{Collections_groupBy(filter:${filter}){_count}}`
      )) as {
        Collections_groupBy: { _count: number }[];
      }
    ).Collections_groupBy[0]?._count ?? 0;

  const subRow = (wrapper: VueWrapper, parent: string, label: string) => {
    const rows = wrapper.findAll("tbody tr");
    const from = rows.findIndex((tr) => tr.find("th").text().includes(parent));
    return rows
      .slice(from + 1)
      .find((tr) => tr.find("th").text().startsWith(label));
  };

  it("shows the second level under every row of the first, from one query for the level", async () => {
    const { sent, wrapper } = await mountSample();
    const open = await countOf(
      '{_and:[{design:{name:{equals:"Cohort"}}},{subpopulations:{status:{name:{equals:"Open"}}}}]}'
    );
    const closed = await countOf(
      '{_and:[{design:{name:{equals:"Registry"}}},{subpopulations:{status:{name:{equals:"Closed"}}}}]}'
    );
    expect(open).toBeGreaterThan(0);
    expect(subRow(wrapper, "Cohort", "Open")?.find("td").text()).toMatch(
      new RegExp(`^${open}$`)
    );
    expect(subRow(wrapper, "Registry", "Closed")?.find("td").text()).toMatch(
      new RegExp(`^${closed}$`)
    );
    const levelQueries = sent.filter(
      (text) => text.includes("subpopulations") && text.includes("orderby")
    );
    expect(levelQueries).toHaveLength(1);
    expect(levelQueries[0]).toContain("design{name label}");
  });

  it("hides and shows the sub-rows of one row without asking the groupBy again", async () => {
    const { sent, wrapper } = await mountSample();
    const before = sent.length;
    const toggle = () =>
      wrapper
        .findAll("tbody tr")
        .find((tr) => tr.find("th").text().includes("Cohort"))!
        .find("th button");
    expect(toggle().attributes("aria-expanded")).toBe("true");
    await toggle().trigger("click");
    expect(toggle().attributes("aria-expanded")).toBe("false");
    expect(subRow(wrapper, "Cohort", "Open")?.text()).not.toContain("Cohort");
    expect(subRow(wrapper, "Registry", "Closed")).toBeDefined();
    await toggle().trigger("click");
    expect(toggle().attributes("aria-expanded")).toBe("true");
    expect(sent).toHaveLength(before);
    expect(wrapper.emitted("update:panel")).toBeUndefined();
  });

  it("names each level in the headers, and offers a cross for each level and no other control", async () => {
    const { wrapper } = await mountSample({
      rows: [dimension("design"), dimension("status")],
    });
    expect(
      wrapper.findAll('thead [id*="-level-"]').map((name) => name.text())
    ).toEqual(["design", "status"]);
    expect(
      wrapper.findAll("thead button").map((control) => control.text())
    ).toEqual(
      expect.arrayContaining([
        "Remove row level design",
        "Remove row level status",
      ])
    );
    expect(
      wrapper
        .findAll("thead button")
        .map((control) => control.text())
        .filter((name) => /^(Change|Add) /.test(name))
    ).toEqual([]);
  });

  it("puts the logo behind the table, outside the scrolling region", async () => {
    const { wrapper } = await mountSample();
    const mark = wrapper.get("[data-watermark]");
    expect(mark.attributes("aria-hidden")).toBe("true");
    expect(mark.attributes("alt")).toBe("");
    expect(mark.classes()).toContain("pointer-events-none");
    expect(mark.classes()).toContain("absolute");
    expect(wrapper.get("[role=region]").find("[data-watermark]").exists()).toBe(
      false
    );
  });

  it("stacks the table, then the logo, then the footer", async () => {
    const sent: QueryFn = async (text) => sampleQuery(text);
    const wrapper = mountPanel(
      sent,
      { panel: pivotPanel({ rows: levels, columns: undefined }) },
      { footer: "<p data-foot>note</p>" }
    );
    await flushPromises();
    const table = wrapper.get("table").element;
    const mark = wrapper.get("[data-watermark]").element;
    const foot = wrapper.get("[data-foot]").element;
    const follows = (a: Element, b: Element) =>
      Boolean(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);
    expect(follows(table, mark)).toBe(true);
    expect(follows(mark, foot)).toBe(true);
  });

  it("titles the panel with the count of the root table grouped by its levels and column", async () => {
    const { wrapper } = await mountSample({ columns: dimension("countries") });
    expect(wrapper.find("h3").text()).toBe(
      "Count of collections grouped by design, subpopulations › status, countries"
    );
  });

  it("names the root table by its label, not by its id", async () => {
    const wrapper = mountPanel(sampleQuery, {
      panel: pivotPanel({ rows: levels, columns: undefined }),
      rootLabel: "Datasets",
    });
    await flushPromises();
    expect(wrapper.find("h3").text()).toBe(
      "Count of datasets grouped by design, subpopulations › status"
    );
  });

  it("has no levels line above the table", async () => {
    const { wrapper } = await mountSample();
    expect(wrapper.find('[aria-label="Row levels"]').exists()).toBe(false);
    expect(wrapper.text()).not.toContain("Rows:");
  });

  const lagging = (
    levelsOver: PivotPanel["rows"],
    over: Partial<PivotPanel> = { columns: undefined }
  ) => {
    const wrapper: VueWrapper = mountPanel(sampleQuery, {
      panel: pivotPanel({ rows: levelsOver, ...over }),
      "onUpdate:panel": async (panel: PivotPanel) => {
        await new Promise((done) => setTimeout(done, 20));
        await wrapper.setProps({ panel });
      },
    });
    return wrapper;
  };
  const later = () => new Promise((done) => setTimeout(done, 60));

  it("shows a grand total row when there is no column dimension, spanning the level columns", async () => {
    const { wrapper } = await mountSample();
    const total = wrapper.findAll("tbody tr").at(-1)!;
    expect(total.find("th").text()).toBe("Total (groups overlap)");
    expect(total.find("th").attributes("colspan")).toBe("2");
    expect(wrapper.text()).not.toContain("Total:");
    expect(total.find("td").text()).toMatch(/^\d+$/);
    expect(
      wrapper.findAll("thead th").filter((th) => th.text() === "Total")
    ).toHaveLength(0);
  });

  const under = (wrapper: VueWrapper, parent: string) => {
    const rows = wrapper.findAll("tbody tr");
    const from = rows.findIndex((tr) => {
      const head = tr.find("th");
      return head.text().includes(parent) && head.attributes("rowspan");
    });
    const span = Number(rows[from]!.find("th").attributes("rowspan"));
    return rows
      .slice(from, from + span)
      .map((tr) => tr.findAll("th").at(-1)!)
      .filter((th) => th.text() !== "Total")
      .map((th) => ({
        label: th.text(),
        control: th.find("button:not([data-zoom])").exists(),
      }));
  };
  const groupsUnder = (wrapper: VueWrapper, parent: string) =>
    under(wrapper, parent)
      .filter((row) => !row.label.startsWith("<empty>") && !row.control)
      .map((row) => row.label.replace(" Show the next 10", ""));

  it("shows more of a level under one parent only, in label order, with no limit in the query, and starts again on a filter change", async () => {
    const { sent, wrapper } = await mountSample({
      rows: [dimension("design"), dimension("countries")],
      order: "label",
    });
    expect(groupsUnder(wrapper, "Cohort")).toHaveLength(10);
    expect(groupsUnder(wrapper, "Case-control")).toHaveLength(9);
    expect(
      wrapper.findAll("button").filter((b) => b.text().startsWith("Show more"))
    ).toHaveLength(1);
    await button(wrapper, "Show more under Cohort").trigger("click");
    await flushPromises();
    expect(groupsUnder(wrapper, "Cohort")).toHaveLength(11);
    expect(groupsUnder(wrapper, "Case-control")).toHaveLength(9);
    const level = sent.find(
      (text) => text.includes("countries") && text.includes("design{name")
    )!;
    expect(level).toContain("orderby:[{countries:{label:ASC,name:ASC}}]");
    expect(level).not.toContain("limit");
    await wrapper.setProps({ filter: { design: { _is_null: false } } });
    await flushPromises();
    expect(groupsUnder(wrapper, "Cohort")).toHaveLength(10);
  });

  it("zooms into the rest under one parent, leaves its siblings, and goes back", async () => {
    const { wrapper } = await mountSample({
      rows: [dimension("design"), dimension("status")],
    });
    expect(groupsUnder(wrapper, "Cohort")).toHaveLength(11);
    expect(groupsUnder(wrapper, "Case-control")).toHaveLength(10);
    const rest = under(wrapper, "Cohort").find((row) =>
      row.label.startsWith("Other groups")
    );
    expect(rest?.label).toBe("Other groups Show the next 10");
    await wrapper
      .findAll("tbody tr")
      .find((tr) => tr.text().startsWith("Other groups"))!
      .find("button[data-zoom]")
      .trigger("click");
    await flushPromises();
    expect(groupsUnder(wrapper, "Cohort")).toHaveLength(1);
    expect(groupsUnder(wrapper, "Case-control")).toHaveLength(10);
    await button(wrapper, "Back to previous under Cohort").trigger("click");
    await flushPromises();
    expect(groupsUnder(wrapper, "Cohort")).toHaveLength(11);
  });

  it("gives the rest under a parent its count and cells from the parent's own cell", async () => {
    const { wrapper } = await mountSample({
      rows: [dimension("design"), dimension("status")],
    });
    const groups = (
      (await sampleQuery(
        '{Collections_groupBy(filter:{design:{name:{equals:"Cohort"}}}){_count status{name}}}'
      )) as { Collections_groupBy: { _count: number; status: unknown }[] }
    ).Collections_groupBy.filter((row) => row.status !== null)
      .map((row) => row._count)
      .sort((a, b) => b - a);
    const rest = groups.slice(10).reduce((a, b) => a + b, 0);
    const row = wrapper
      .findAll("tbody tr")
      .find((tr) => tr.text().startsWith("Other groups"))!;
    expect(rest).toBeGreaterThan(0);
    expect(row.find("td").text()).toBe(String(rest));
  });

  it("counts none under a list level from the roots with a value", async () => {
    const { wrapper } = await mountSample({
      rows: [dimension("design"), dimension("countries")],
      columns: dimension("status"),
    });
    const all = await countOf('{design:{name:{equals:"Cohort"}}}');
    const valued = await countOf(
      '{_and:[{design:{name:{equals:"Cohort"}}},{countries:{_is_null:false}}]}'
    );
    const none = wrapper
      .findAll("tbody tr")
      .slice(1)
      .find((tr) => tr.find("th").text().startsWith("<empty>"));
    const lacking = all - valued;
    expect(lacking).toBeGreaterThan(0);
    expect(none?.findAll("td").at(-1)?.text()).toBe(String(lacking));
  });

  it("opens every row again when a level is added or removed", async () => {
    const { wrapper } = await mountSample();
    const toggle = () =>
      wrapper
        .findAll("tbody tr")
        .find((tr) => tr.find("th").text().includes("Cohort"))!
        .find("th button");
    await toggle().trigger("click");
    expect(toggle().attributes("aria-expanded")).toBe("false");
    await wrapper.setProps({
      panel: pivotPanel({
        rows: [dimension("design"), dimension("status")],
        columns: undefined,
      }),
    });
    await flushPromises();
    expect(toggle().attributes("aria-expanded")).toBe("true");
  });
});

describe("removing a dimension in place", () => {
  const cross = (wrapper: VueWrapper, name: string) =>
    wrapper.findAll("thead button").find((b) => b.text() === name)!;

  const twoLevels = () =>
    pivotPanel({
      rows: [dimension("design"), dimension("status")],
      selected: { rows: ["A"], columns: ["NL"] },
    });

  it("removes the row level whose cross is pressed and keeps the rest", async () => {
    const wrapper = mountPanel(fakeGroupBy().query, { panel: twoLevels() });
    await flushPromises();
    await cross(wrapper, "Remove row level design").trigger("click");
    const next = wrapper.emitted<[PivotPanel]>("update:panel")![0]![0];
    expect(next!.rows).toEqual([dimension("status")]);
    expect(next!.columns).toEqual(dimension("countries"));
    expect(next!.selected).toEqual({ rows: [], columns: ["NL"] });
  });

  it("removes the column dimension and its selection", async () => {
    const wrapper = mountPanel(fakeGroupBy().query, { panel: twoLevels() });
    await flushPromises();
    await cross(wrapper, "Remove column countries").trigger("click");
    const next = wrapper.emitted<[PivotPanel]>("update:panel")![0]![0];
    expect(next).not.toHaveProperty("columns");
    expect(next!.rows).toEqual(twoLevels().rows);
    expect(next!.selected).toEqual({ rows: ["A"], columns: [] });
  });

  it("shows an empty state with no query when a table has no fields", async () => {
    const fake = fakeGroupBy();
    const wrapper = mountPanel(fake.query, {
      panel: pivotPanel({ rows: [], columns: undefined }),
    });
    await flushPromises();
    expect(wrapper.get("h3").text()).toBe("Empty table");
    expect(wrapper.get("[data-empty-table]").text()).toContain("no fields");
    expect(wrapper.find("table").exists()).toBe(false);
    expect(fake.sent).toEqual([]);
  });

  it("loads the table once a field is added to an empty one", async () => {
    const fake = fakeGroupBy();
    const wrapper = mountPanel(fake.query, {
      panel: pivotPanel({ rows: [], columns: undefined }),
    });
    await flushPromises();
    await wrapper.setProps({
      panel: pivotPanel({ rows: [dimension("design")], columns: undefined }),
    });
    await flushPromises();
    expect(wrapper.find("table").exists()).toBe(true);
    expect(wrapper.find("[data-empty-table]").exists()).toBe(false);
    expect(fake.sent.length).toBeGreaterThan(0);
  });
});

describe("a year row level", () => {
  const year = (y: number, n: number) => ({
    _count: n,
    collectionStartActual: { name: `${y}-01-01,${y + 1}-01-01`, label: `${y}` },
  });
  const query: QueryFn = async (text) =>
    text.includes("name label")
      ? {
          Collections_groupBy: [
            year(2001, 5),
            year(2002, 7),
            { _count: 2, collectionStartActual: null },
          ],
        }
      : { Collections_groupBy: [{ _count: 14 }] };
  const years = pivotPanel({
    rows: [dimension("collectionStartActual")],
    columns: undefined,
  });

  it("lists the group with no value unless the panel hides <empty>", async () => {
    const showing = mountPanel(query, { panel: years });
    await flushPromises();
    expect(showing.text()).toContain("<empty>");
    const hiding = mountPanel(query, {
      panel: { ...years, hideNone: true },
    });
    await flushPromises();
    expect(hiding.text()).toContain("2002");
    expect(hiding.text()).not.toContain("<empty>");
  });
});
