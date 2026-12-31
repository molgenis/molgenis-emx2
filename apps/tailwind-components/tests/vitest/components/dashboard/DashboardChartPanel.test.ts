import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import DashboardChartPanel from "../../../../app/components/dashboard/DashboardChartPanel.vue";
import ColumnChart from "../../../../app/components/viz/ColumnChart/ColumnChart.vue";
import PieChart from "../../../../app/components/viz/PieChart/PieChart.vue";
import { categoricalColors, mutedColor } from "../../../../app/utils/viz";
import type { IDashboardPanel, IGroupByRow } from "../../../../types/dashboard";
import { columnsOf, dimension } from "../../utils/dashboard/fixtures";

type ChartPanel = Extract<IDashboardPanel, { kind: "chart" }>;
type QueryFn = (query: string, signal: AbortSignal) => Promise<unknown>;

const chartPanel = (over: Partial<ChartPanel> = {}): ChartPanel => ({
  id: "p1",
  kind: "chart",
  layout: { height: 4, width: 1 },
  dimension: dimension("status"),
  view: "chart",
  order: "count",
  selected: [],
  ...over,
});

const named = (prefix: string, counts: number[]) =>
  counts.map((count, i) => [`${prefix}${i + 1}`, count] as const);

const toRows = (
  field: string,
  groups: (readonly [string, number])[]
): IGroupByRow[] =>
  groups.map(([name, count]) => ({ _count: count, [field]: { name } }));

const statusGroups = [
  ...named("Status ", [20, 10, 8, 6, 5, 4, 3, 2, 2, 2]),
  ...named("More ", [2, 2, 2, 2, 1, 1, 1, 1, 1, 1]),
  ...named("Tail ", [2, 2, 2, 2, 2, 2, 2]),
];
const countryGroups = [
  ...named("Land ", [40, 30, 20, 15, 12, 10, 8, 6, 4, 3]),
  ...named("Extra ", [2, 1]),
];

interface IFakeGroupBy {
  total: number;
  withValue: number;
  field: string;
  groups: (readonly [string, number])[];
}

function fakeGroupBy(groupBy: IFakeGroupBy) {
  const sent: string[] = [];
  const query: QueryFn = async (text) => {
    sent.push(text);
    if (text.includes("orderby")) {
      const offset = Number(/offset:(\d+)/.exec(text)?.[1]);
      const limit = Number(/limit:(\d+)/.exec(text)?.[1]);
      return {
        Collections_groupBy: toRows(
          groupBy.field,
          groupBy.groups.slice(offset, offset + limit)
        ),
      };
    }
    const count = text.includes("_is_null:false")
      ? groupBy.withValue
      : groupBy.total;
    return { Collections_groupBy: [{ _count: count }] };
  };
  return { sent, query };
}

const statusGroupBy = () =>
  fakeGroupBy({
    total: 100,
    withValue: 90,
    field: "status",
    groups: statusGroups,
  });

const countriesGroupBy = () =>
  fakeGroupBy({
    total: 100,
    withValue: 80,
    field: "countries",
    groups: countryGroups,
  });

const mounted: VueWrapper[] = [];

function mountPanel(
  query: QueryFn,
  props: Record<string, unknown> = {},
  columnsKey = "status"
) {
  const wrapper = mount(DashboardChartPanel, {
    props: {
      root: "Collections",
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

const barLabels = (wrapper: VueWrapper) =>
  wrapper.findAll("g.rect-group").map((group) => group.attributes("data-x"));

const barNames = (wrapper: VueWrapper) =>
  barLabels(wrapper).map((label) => label?.replace(/ \(\d+\)$/, ""));

const buttons = (wrapper: VueWrapper) =>
  wrapper.findAll("button").map((b) => b.text());

const button = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((b) => b.text() === label)!;

const pagedTo = (sent: string[], offset: number) =>
  sent.some(
    (text) => text.includes("orderby") && text.includes(`offset:${offset}`)
  );

const zoom = async (wrapper: VueWrapper) => {
  await wrapper.find('g[data-group="Other groups"] path').trigger("click");
  await flushPromises();
};

const countriesPanel = () => chartPanel({ dimension: dimension("countries") });

describe("the header", () => {
  it("holds the title and the actions slot, with no order control and no view toggle", async () => {
    const wrapper = mountPanel(statusGroupBy().query, {});
    await flushPromises();
    const header = wrapper.get("header");
    expect([...header.element.children].map((child) => child.tagName)).toEqual([
      "H3",
    ]);
    expect(wrapper.find("[role=listbox], select, [role=option]").exists()).toBe(
      false
    );
    expect(buttons(wrapper)).not.toContain("Show table");
  });
});

describe("bar labels", () => {
  it("show the full label followed by its count in brackets, and never a percentage", async () => {
    const long = "A very long ontology term ".repeat(6).trim();
    const groupBy = fakeGroupBy({
      total: 100,
      withValue: 90,
      field: "countries",
      groups: [
        [long, 40],
        ["Short", 12],
      ],
    });
    const wrapper = mountPanel(
      groupBy.query,
      { panel: countriesPanel() },
      "countries"
    );
    await flushPromises();
    expect(barLabels(wrapper)).toEqual([
      `${long} (40)`,
      "Short (12)",
      "none (10)",
    ]);
    const ticks = wrapper.findAll("g.x-axis g.tick").map((tick) =>
      tick
        .findAll("tspan")
        .map((line) => line.text())
        .join(" ")
    );
    expect(ticks).toEqual([`${long} (40)`, "Short (12)", "none (10)"]);
    expect(wrapper.find("svg").text()).not.toContain("%");
  });
});

describe("total and title", () => {
  it("puts the logo behind the chart, and behind the table view, but not in the footer", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    const mark = wrapper.get("[data-watermark]");
    expect(mark.attributes("aria-hidden")).toBe("true");
    expect(mark.attributes("alt")).toBe("");
    expect(mark.classes()).toContain("pointer-events-none");
    expect(mark.classes()).toContain("absolute");
    expect(mark.classes()).toContain("w-24");
    expect(
      mark.classes().filter((name) => /^w-\d+\/\d+$|max-w/.test(name))
    ).toEqual([]);
    expect(wrapper.get(".chart").find("[data-watermark]").exists()).toBe(true);
    await wrapper.setProps({ panel: chartPanel({ view: "table" }) });
    await flushPromises();
    expect(wrapper.findAll("[data-watermark]")).toHaveLength(1);
    expect(
      wrapper
        .get("[data-watermark]")
        .element.nextElementSibling?.getAttribute("role")
    ).toBe("region");
  });

  it("shows the root total below the title, in either view", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    const order = () => {
      const heading = wrapper.find("h3").element;
      const total = wrapper
        .findAll("p")
        .find((p) => p.text().startsWith("Total"))!.element;
      return heading.compareDocumentPosition(total);
    };
    expect(wrapper.text()).toContain("Total: 100");
    expect(order() & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    await wrapper.setProps({ panel: chartPanel({ view: "table" }) });
    expect(wrapper.findAll("h3")).toHaveLength(1);
    expect(order() & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("titles the panel with the count of the root table grouped by its dimension", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    expect(wrapper.find("h3").text()).toBe(
      "Count of collections grouped by status"
    );
  });

  it("names the root table by its label, not by its id", async () => {
    const wrapper = mountPanel(statusGroupBy().query, {
      rootLabel: "Datasets",
    });
    await flushPromises();
    expect(wrapper.find("h3").text()).toBe(
      "Count of datasets grouped by status"
    );
  });

  it("scrolls inside a focusable region named after the panel, so a keyboard user can reach it", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    const region = wrapper.find('[role="region"]');
    expect(region.attributes("tabindex")).toBe("0");
    expect(region.attributes("aria-label")).toBe(
      "Count of collections grouped by status, content"
    );
    expect(region.text()).toContain("Total: 100");
  });

  it("shows 0 when the groupBy returns no groups", async () => {
    const query: QueryFn = async () => ({ Collections_groupBy: [] });
    const wrapper = mountPanel(query);
    await flushPromises();
    expect(wrapper.text()).toContain("Total: 0");
    expect(sliceNames(wrapper)).toEqual([]);
  });
});

describe("chart choice", () => {
  it("draws a pie of the top 10, the rest and none for a dimension that splits the roots", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    expect(sliceNames(wrapper)).toEqual([
      ...statusGroups.slice(0, 10).map(([name]) => name),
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
    expect(buttons(wrapper)).not.toContain("Back");
    expect(buttons(wrapper)).not.toContain("Show next 10");
    expect(wrapper.text()).not.toContain("Within the other");
    expect(wrapper.text()).not.toContain("more than 100%");
  });

  it("draws horizontal bars with none, and show next 10 for a dimension whose groups overlap", async () => {
    const groupBy = countriesGroupBy();
    const wrapper = mountPanel(
      groupBy.query,
      { panel: countriesPanel() },
      "countries"
    );
    await flushPromises();
    expect(barNames(wrapper)).toHaveLength(11);
    expect(barNames(wrapper).at(-1)).toBe("none");
    expect(sliceNames(wrapper)).toEqual([]);
    expect(wrapper.text()).not.toContain("more than one group");
    expect(wrapper.text()).not.toContain("100%");
    expect(buttons(wrapper)).not.toContain("Back");
    await button(wrapper, "Show next 10").trigger("click");
    await flushPromises();
    expect(pagedTo(groupBy.sent, 10)).toBe(true);
  });
});

describe("rest and back", () => {
  it("a click on the rest asks for the next page", async () => {
    const groupBy = statusGroupBy();
    const wrapper = mountPanel(groupBy.query);
    await flushPromises();
    await zoom(wrapper);
    expect(pagedTo(groupBy.sent, 10)).toBe(true);
    expect(wrapper.emitted("update:panel")).toBeUndefined();
  });

  it("a rest page zooms in: the next 10 and the remaining rest, without none, within the rest it came from", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    await zoom(wrapper);
    expect(sliceNames(wrapper)).toEqual([
      ...statusGroups.slice(10, 20).map(([name]) => name),
      "Other groups",
    ]);
    expect(
      wrapper.find('g[data-group="Other groups"]').attributes("data-value")
    ).toBe("14");
    expect(wrapper.text()).toContain("Within the other 28 of 100");
    await button(wrapper, "Back").trigger("click");
    await flushPromises();
    expect(wrapper.text()).not.toContain("Within the other");
    expect(sliceNames(wrapper)).toContain("none");
  });

  it("ignores paging clicks while the next page loads", async () => {
    const pending: QueryFn = (text) =>
      text.includes("offset:10")
        ? new Promise(() => {})
        : statusGroupBy().query(text, new AbortController().signal);
    const sent: string[] = [];
    const wrapper = mountPanel((text, signal) => {
      sent.push(text);
      return pending(text, signal);
    });
    await flushPromises();
    await zoom(wrapper);
    await zoom(wrapper);
    expect(pagedTo(sent, 10)).toBe(true);
    expect(pagedTo(sent, 20)).toBe(false);
  });

  it("asks only for the new page and keeps the earlier ones", async () => {
    const groupBy = statusGroupBy();
    const wrapper = mountPanel(groupBy.query);
    await flushPromises();
    const before = groupBy.sent.length;
    expect(before).toBe(3);
    await zoom(wrapper);
    const added = groupBy.sent.slice(before);
    expect(added).toHaveLength(3);
    expect(added.filter((text) => text.includes("orderby"))).toEqual([
      expect.stringContaining("offset:10"),
    ]);
  });

  it("goes back to the first page when the filter changes", async () => {
    const groupBy = statusGroupBy();
    const wrapper = mountPanel(groupBy.query);
    await flushPromises();
    await zoom(wrapper);
    const before = groupBy.sent.length;
    await wrapper.setProps({ filter: { design: { name: { equals: "X" } } } });
    await flushPromises();
    const added = groupBy.sent
      .slice(before)
      .filter((t) => t.includes("orderby"));
    expect(added).toHaveLength(1);
    expect(added[0]).toContain("offset:0");
  });
});

describe("label order", () => {
  const labelPanel = () => chartPanel({ order: "label" });

  it("shows horizontal bars where count order shows a pie, all groups in the order given, none last", async () => {
    const groupBy = statusGroupBy();
    const wrapper = mountPanel(groupBy.query, { panel: labelPanel() });
    await flushPromises();
    expect(wrapper.find("g.pie-group").exists()).toBe(false);
    expect(barNames(wrapper)).toEqual([
      ...statusGroups.slice(0, 10).map(([name]) => name),
      "none",
    ]);
    expect(groupBy.sent.some((text) => text.includes("_count:DESC"))).toBe(
      false
    );
  });

  it("shows more groups from the next page and keeps the earlier ones", async () => {
    const wrapper = mountPanel(statusGroupBy().query, { panel: labelPanel() });
    await flushPromises();
    await button(wrapper, "Show next 10").trigger("click");
    await flushPromises();
    expect(barNames(wrapper)).toEqual([
      ...statusGroups.slice(0, 20).map(([name]) => name),
      "none",
    ]);
  });

  it("reloads in the new order when the order changes on a mounted panel", async () => {
    const groupBy = statusGroupBy();
    const wrapper = mountPanel(groupBy.query);
    await flushPromises();
    const before = groupBy.sent.length;
    await wrapper.setProps({ panel: chartPanel({ order: "label" }) });
    await flushPromises();
    const added = groupBy.sent
      .slice(before)
      .filter((t) => t.includes("orderby"));
    expect(added).toHaveLength(1);
    expect(added[0]).toContain("offset:0");
    expect(added[0]).not.toContain("_count:DESC");
  });

  it("offers no order for years, which stay in value order", async () => {
    const wrapper = mountPanel(
      async () => ({ Collections_groupBy: [{ _count: 3 }] }),
      { panel: chartPanel({ dimension: dimension("startDate") }) },
      "startDate"
    );
    await flushPromises();
    expect(wrapper.find("[role=combobox]").exists()).toBe(false);
  });
});

describe("none on a path through a list", () => {
  const real = Array.from({ length: 12 }, (_, i) => ({
    _count: 50 - i,
    subpopulations: { countries: { name: `Land ${i + 1}` } },
  }));
  const query: QueryFn = async (text) => {
    if (!text.includes("orderby")) {
      return {
        Collections_groupBy: [{ _count: text.includes("_is_null") ? 70 : 100 }],
      };
    }
    return { Collections_groupBy: real };
  };
  const nested = () => [columnsOf.subpopulations!, columnsOf.countries!];
  const nestedPanel = (over: Partial<ChartPanel> = {}) =>
    chartPanel({
      dimension: dimension("subpopulations", "countries"),
      ...over,
    });

  it("is shown in the table with no hint, no checkbox and no button", async () => {
    const wrapper = mount(DashboardChartPanel, {
      props: {
        root: "Collections",
        panel: nestedPanel({ view: "table" }),
        query,
        columns: nested(),
      },
      attachTo: document.body,
    });
    mounted.push(wrapper);
    await flushPromises();
    const row = wrapper
      .findAll("tbody tr")
      .find((tr) => tr.find("td").text().startsWith("none"))!;
    expect(row.findAll("td")[1]!.text()).toBe("30");
    expect(row.find("button").exists()).toBe(false);
    expect(row.find("input").exists()).toBe(false);
    expect(row.find("td").text()).toBe("none");
    expect(wrapper.text()).not.toContain("Cannot be selected");
  });

  it("does not select when its bar is clicked", async () => {
    const wrapper = mount(DashboardChartPanel, {
      props: {
        root: "Collections",
        panel: nestedPanel(),
        query,
        columns: nested(),
      },
      attachTo: document.body,
    });
    mounted.push(wrapper);
    await flushPromises();
    const bar = wrapper.find('g.rect-group[data-x^="none ("] rect');
    expect(bar.classes()).toContain("pointer-events-none");
    await bar.trigger("click");
    expect(wrapper.emitted("update:panel")).toBeUndefined();
    const others = wrapper
      .findAll("g.rect-group rect")
      .filter((rect) => rect.element !== bar.element);
    others.forEach((rect) =>
      expect(rect.classes()).not.toContain("pointer-events-none")
    );
  });
});

describe("table view", () => {
  it("has no toggle of its own: the view comes from the panel and is set in the panel settings", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    expect(buttons(wrapper)).not.toContain("Show table");
    expect(wrapper.find("table").exists()).toBe(false);
    await wrapper.setProps({ panel: chartPanel({ view: "table" }) });
    await flushPromises();
    expect(buttons(wrapper)).not.toContain("Show chart");
    expect(wrapper.find("table").exists()).toBe(true);
  });

  it("lists the same groups and counts instead of the chart, with no Share column and no percentage", async () => {
    const wrapper = mountPanel(statusGroupBy().query, {
      panel: chartPanel({ view: "table" }),
    });
    await flushPromises();
    const cells = wrapper
      .findAll("tbody tr")
      .map((tr) => tr.findAll("td").map((td) => td.text()));
    expect(cells).toHaveLength(12);
    expect(cells[0]).toEqual(["Status 1", "20"]);
    expect(cells.slice(-2)).toEqual([
      ["Other groups", "28"],
      ["none", "10"],
    ]);
    expect(wrapper.findAll("thead th").map((th) => th.text())).toEqual([
      "Group",
      "Count",
    ]);
    expect(wrapper.find("table").text()).not.toContain("Share");
    expect(wrapper.find("table").text()).not.toContain("%");
    expect(wrapper.find(".chart").exists()).toBe(false);
  });

  it("on a rest page the table lists the groups of the rest", async () => {
    const wrapper = mountPanel(statusGroupBy().query, {
      panel: chartPanel({ view: "table" }),
    });
    await flushPromises();
    await button(wrapper, "Other groups").trigger("click");
    await flushPromises();
    const cells = wrapper
      .findAll("tbody tr")
      .map((tr) => tr.findAll("td").map((td) => td.text()));
    expect(cells[0]).toEqual(["More 1", "2"]);
    expect(cells.at(-1)).toEqual(["Other groups", "14"]);
  });
});

describe("selection", () => {
  it("a click on a slice selects its group, and a second click removes it", async () => {
    const wrapper = mountPanel(statusGroupBy().query, {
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
    const wrapper = mountPanel(
      countriesGroupBy().query,
      { panel },
      "countries"
    );
    await flushPromises();
    await wrapper
      .find('g.rect-group[data-x="Land 2 (30)"] rect')
      .trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [{ ...panel, selected: ["Land 2"] }],
    ]);
  });

  it("highlights the selection: every slice keeps its own colour, the unselected ones at 40% alpha, and no Selected line", async () => {
    const wrapper = mountPanel(statusGroupBy().query, {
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
    const others = Object.entries(fills).filter(([key]) => key !== "Status 2");
    others.forEach(([, fill]) => expect(fill).toMatch(/^#[0-9a-f]{6}66$/i));
    expect(new Set(others.map(([, fill]) => fill)).size).toBe(others.length);
    expect(wrapper.text()).not.toContain("Selected:");
  });

  it("outlines each selected slice with a path drawn after all slices, and no unselected one", async () => {
    const wrapper = mountPanel(statusGroupBy().query, {
      panel: chartPanel({ selected: ["Status 2", "Status 1"] }),
    });
    await flushPromises();
    const outlines = wrapper.findAll("path.pie-outline");
    expect(outlines.map((o) => o.attributes("data-group")).sort()).toEqual([
      "Status 1",
      "Status 2",
    ]);
    outlines.forEach((outline) => {
      expect(outline.attributes("fill")).toBe("none");
      expect(Number(outline.attributes("stroke-width"))).toBeGreaterThanOrEqual(
        2
      );
      expect(outline.attributes("pointer-events")).toBe("none");
    });
    const all = [...wrapper.element.querySelectorAll("path")];
    const lastSlice = Math.max(
      ...all.map((p, i) => (p.classList.contains("pie-segments") ? i : -1))
    );
    outlines.forEach((outline) => {
      const element = outline.element;
      expect(element).toBeInstanceOf(SVGPathElement);
      if (element instanceof SVGPathElement) {
        expect(all.indexOf(element)).toBeGreaterThan(lastSlice);
      }
    });
  });

  it("draws no outline on a pie without a selection", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    expect(wrapper.findAll("path.pie-outline")).toHaveLength(0);
  });

  it("outlines the selected bar and no other", async () => {
    const wrapper = mountPanel(
      countriesGroupBy().query,
      { panel: { ...countriesPanel(), selected: ["Land 2"] } },
      "countries"
    );
    await flushPromises();
    const strokes = Object.fromEntries(
      wrapper.findAll("g.rect-group").map((g) => {
        const rect = g.find("rect");
        return [
          g.attributes("data-x")?.replace(/ \(\d+\)$/, ""),
          [rect.attributes("stroke"), rect.attributes("stroke-width")],
        ];
      })
    );
    expect(strokes["Land 2"]![0]).toBe("var(--chart-text)");
    expect(Number(strokes["Land 2"]![1])).toBeGreaterThanOrEqual(2);
    expect(strokes["Land 1"]).toEqual([undefined, undefined]);
  });

  it("lets a long title wrap onto more lines instead of cutting it", async () => {
    const wrapper = mountPanel(statusGroupBy().query);
    await flushPromises();
    const heading = wrapper.get("h3");
    expect(heading.classes()).not.toContain("truncate");
    expect(heading.attributes("title")).toBeUndefined();
  });

  it("highlights the selected bar with the muted colour on the others", async () => {
    const wrapper = mountPanel(
      countriesGroupBy().query,
      { panel: { ...countriesPanel(), selected: ["Land 2"] } },
      "countries"
    );
    await flushPromises();
    const fills = Object.fromEntries(
      wrapper
        .findAll("g.rect-group")
        .map((g) => [
          g.attributes("data-x")?.replace(/ \(\d+\)$/, ""),
          g.find("rect").attributes("fill"),
        ])
    );
    expect(fills["Land 2"]).not.toBe(mutedColor);
    expect(fills["Land 1"]).toBe(mutedColor);
  });

  it("hands the bars on unchanged when the page passes an equal panel again", async () => {
    const panel = { ...countriesPanel(), selected: ["Land 2"] };
    const wrapper = mountPanel(
      countriesGroupBy().query,
      { panel },
      "countries"
    );
    await flushPromises();
    const before = wrapper.findComponent(ColumnChart).props("chartData");
    await wrapper.setProps({
      panel: { ...panel, selected: [...panel.selected] },
    });
    expect(wrapper.findComponent(ColumnChart).props("chartData")).toBe(before);
  });

  it("hands the slice colours on unchanged when the page passes an equal panel again", async () => {
    const panel = chartPanel({ selected: ["Status 2"] });
    const wrapper = mountPanel(statusGroupBy().query, { panel });
    await flushPromises();
    const before = wrapper.findComponent(PieChart).props("colorPalette");
    await wrapper.setProps({
      panel: { ...panel, selected: [...panel.selected] },
    });
    expect(wrapper.findComponent(PieChart).props("colorPalette")).toBe(before);
  });

  it("hands the bars on new colours when the selection changes", async () => {
    const panel = { ...countriesPanel(), selected: ["Land 2"] };
    const wrapper = mountPanel(
      countriesGroupBy().query,
      { panel },
      "countries"
    );
    await flushPromises();
    const before = wrapper.findComponent(ColumnChart).props("chartData");
    await wrapper.setProps({ panel: { ...panel, selected: ["Land 1"] } });
    expect(wrapper.findComponent(ColumnChart).props("chartData")).not.toBe(
      before
    );
  });

  it("keeps a group's colour when the filter reorders the counts", async () => {
    const swapped = (text: string, signal: AbortSignal) =>
      statusGroupBy()
        .query(text, signal)
        .then((response) => {
          const rows = Reflect.get(response as object, "Collections_groupBy");
          if (text.includes("orderby"))
            rows.splice(0, 10, ...rows.slice(0, 10).reverse());
          return response;
        });
    const wrapper = mountPanel(statusGroupBy().query);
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

  it("shows each group's selection as a checkbox named by the group label, and toggles it", async () => {
    const wrapper = mountPanel(statusGroupBy().query, {
      panel: chartPanel({ view: "table", selected: ["Status 2"] }),
    });
    await flushPromises();
    const boxes = wrapper.findAll<HTMLInputElement>(
      'tbody input[type="checkbox"]'
    );
    const named = boxes.map((box) => [
      box.element.closest("label")?.textContent?.trim(),
      box.element.checked,
    ]);
    expect(named.slice(0, 3)).toEqual([
      ["Status 1", false],
      ["Status 2", true],
      ["Status 3", false],
    ]);
    await boxes[0]!.setValue(true);
    await boxes[1]!.setValue(false);
    expect(wrapper.emitted("update:panel")).toEqual([
      [chartPanel({ view: "table", selected: ["Status 2", "Status 1"] })],
      [chartPanel({ view: "table", selected: [] })],
    ]);
  });

  it("the rest row in the table has no checkbox and pages, and a group with the rest's name keeps its own checkbox", async () => {
    const clash = fakeGroupBy({
      total: 100,
      withValue: 100,
      field: "status",
      groups: [["Other groups", 30], ...statusGroups.slice(0, 9), ["Last", 2]],
    });
    const wrapper = mountPanel(clash.query, {
      panel: chartPanel({ view: "table" }),
    });
    await flushPromises();
    const rest = wrapper
      .findAll("tbody tr")
      .find((tr) => tr.text().startsWith("Other groups (2)"))!;
    expect(rest.find("input").exists()).toBe(false);
    const own = wrapper
      .findAll("tbody tr")
      .find((tr) => tr.find("label").text() === "Other groups")!;
    await own.get('input[type="checkbox"]').setValue(true);
    expect(wrapper.emitted("update:panel")).toEqual([
      [chartPanel({ view: "table", selected: ["Other groups"] })],
    ]);
    await button(wrapper, "Other groups (2)").trigger("click");
    await flushPromises();
    expect(pagedTo(clash.sent, 10)).toBe(true);
  });
});

describe("query log", () => {
  it("has no Show query in its body, and hands its queries and raw responses to the parent", async () => {
    const groupBy = statusGroupBy();
    const wrapper = mountPanel(groupBy.query);
    await flushPromises();
    expect(buttons(wrapper)).not.toContain("Show query");
    const entries = wrapper.emitted("log")!.at(-1)![0] as {
      query: string;
      response: string;
    }[];
    expect(entries.map((entry) => entry.query).sort()).toEqual(
      [...groupBy.sent].sort()
    );
    expect(groupBy.sent).toHaveLength(3);
    expect(entries.map((entry) => entry.response)).toContain(
      JSON.stringify({ Collections_groupBy: [{ _count: 100 }] }, null, 2)
    );
  });

  it("puts show next 10 inside the chart as its last row, and the total at the bottom of the panel", async () => {
    const wrapper = mountPanel(
      countriesGroupBy().query,
      { panel: countriesPanel() },
      "countries"
    );
    await flushPromises();
    const more = wrapper.get("g.x-axis foreignObject button");
    expect(more.text()).toBe("Show next 10");
    const footer = wrapper.get("p").element.parentElement!;
    expect(footer.textContent).toContain("Total: 100");
    expect(footer.textContent).not.toContain("Show");
    expect(footer.nextElementSibling).toBeNull();
  });

  it("puts show next 10 in the table view as its last row", async () => {
    const wrapper = mountPanel(
      countriesGroupBy().query,
      { panel: { ...countriesPanel(), view: "table" } },
      "countries"
    );
    await flushPromises();
    const rows = wrapper.findAll("tbody tr");
    const last = rows.at(-1)!;
    expect(last.text()).toBe("Show next 10");
    expect(last.get("button").text()).toBe("Show next 10");
    expect(rows).toHaveLength(12);
  });
});

describe("errors and cancelling", () => {
  it("shows the backend message in this panel only", async () => {
    const failing: QueryFn = async () => {
      throw new Error("Query timed out after 10 s");
    };
    const failed = mountPanel(failing);
    const healthy = mountPanel(statusGroupBy().query);
    await flushPromises();
    expect(failed.find('[role="alert"]').text()).toContain(
      "Query timed out after 10 s"
    );
    expect(healthy.find('[role="alert"]').exists()).toBe(false);
    expect(healthy.text()).toContain("Total: 100");
  });

  it("loads again from Try again in the error", async () => {
    const groupBy = statusGroupBy().query;
    let failing = true;
    const query: QueryFn = async (text, signal) => {
      if (failing) throw new Error("Query timed out after 10 s");
      return groupBy(text, signal);
    };
    const wrapper = mountPanel(query);
    await flushPromises();
    failing = false;
    await wrapper
      .findAll('[role="alert"] button')
      .find((button) => button.text() === "Try again")!
      .trigger("click");
    await flushPromises();
    expect(wrapper.find('[role="alert"]').exists()).toBe(false);
    expect(wrapper.text()).toContain("Total: 100");
  });

  it("drops the late response of a query a filter change replaced", async () => {
    const calls: { query: string; resolve: (value: unknown) => void }[] = [];
    const query: QueryFn = (text) =>
      new Promise((resolve) => {
        calls.push({ query: text, resolve });
      });
    const wrapper = mountPanel(query, {
      panel: chartPanel({ view: "table" }),
      filter: { design: { name: { equals: "Cohort" } } },
    });
    await flushPromises();
    const first = [...calls];
    await wrapper.setProps({
      filter: { design: { name: { equals: "Registry" } } },
    });
    await flushPromises();
    const second = calls.slice(first.length);
    for (const call of second) {
      call.resolve({ Collections_groupBy: [{ _count: 7 }] });
    }
    await flushPromises();
    for (const call of first) {
      call.resolve({ Collections_groupBy: [{ _count: 999 }] });
    }
    await flushPromises();
    expect(wrapper.text()).toContain("Total: 7");
    expect(wrapper.text()).not.toContain("999");
  });
});

describe("dates", () => {
  const year = (y: number, count: number): IGroupByRow => ({
    _count: count,
    collectionStartActual: {
      name: `${y}-01-01,${y + 1}-01-01`,
      label: `${y}`,
    },
  });
  const datePanel = chartPanel({
    dimension: dimension("collectionStartActual"),
  });

  function dateGroupBy() {
    const sent: string[] = [];
    const query: QueryFn = async (text) => {
      sent.push(text);
      if (!text.includes("name label")) {
        return { Collections_groupBy: [{ _count: 30 }] };
      }
      return {
        Collections_groupBy: [
          year(2001, 5),
          year(2002, 7),
          year(2003, 9),
          { _count: 2, collectionStartActual: null },
        ],
      };
    };
    return { sent, query };
  }

  it("draws every year as horizontal bars with no rest, and a click selects it", async () => {
    const groupBy = dateGroupBy();
    const wrapper = mountPanel(
      groupBy.query,
      { panel: datePanel },
      "collectionStartActual"
    );
    await flushPromises();
    expect(barNames(wrapper)).toEqual(["2001", "2002", "2003", "none"]);
    expect(sliceNames(wrapper)).toEqual([]);
    expect(buttons(wrapper)).not.toContain("Show next 10");
    expect(buttons(wrapper)).not.toContain("Back");
    expect(groupBy.sent.some((text) => text.includes("limit"))).toBe(false);
    await wrapper.find('g.rect-group[data-x^="2002 ("] rect').trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [{ ...datePanel, selected: ["2002-01-01,2003-01-01"] }],
    ]);
  });
});
