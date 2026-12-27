import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import CubePivotPanel from "../../../../app/components/cube/CubePivotPanel.vue";
import { NONE_HINT } from "../../../../app/utils/cube/axis";
import {
  loadSamplePaths,
  sampleQuery,
} from "../../../../app/utils/cube/sampleCube";
import type { ICubePanel } from "../../../../types/cube";
import { dimension, resolve } from "../../utils/cube/fixtures";

type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;
type QueryFn = (query: string, signal: AbortSignal) => Promise<unknown>;
type Groups = [string, number][];

const pivotPanel = (over: Partial<PivotPanel> = {}): PivotPanel => ({
  id: "p1",
  kind: "pivot",
  layout: { height: "full", width: 2 },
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

function fakeCube(over: IFake = {}) {
  const sent: string[] = [];
  const designList = over.designs ?? designs;
  const countryList = over.countries ?? countries;
  const query: QueryFn = async (asked) => {
    sent.push(asked);
    const text = asked.replaceAll("label:ASC,", "");
    const cube = (rows: unknown[]) => ({ Collections_cube: rows });
    const named = (field: string, [name, count]: [string, number]) => ({
      _count: count,
      [field]: { name },
    });
    if (text.includes("orderby")) {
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
      const total = over.total ?? 100;
      if (!text.includes("_is_null:false")) return cube([{ _count: total }]);
      if (text.includes("status:{_is_null:false}"))
        return cube([{ _count: 28 }]);
      if (text.includes("design:{_is_null:false}")) {
        return cube([{ _count: over.withValueDesign ?? 90 }]);
      }
      return cube([{ _count: over.withValueCountry ?? 80 }]);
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
    if (text.includes("_count status{name label}")) {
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

const headName = (th: {
  find: (s: string) => { exists: () => boolean; text: () => string };
  text: () => string;
}) => (th.find("span").exists() ? th.find("span").text() : th.text());

const mounted: VueWrapper[] = [];

async function pickLevel(
  wrapper: VueWrapper,
  opener: string,
  label: string,
  typed: string
) {
  await button(wrapper, opener).trigger("click");
  await flushPromises();
  await vi.waitFor(() =>
    expect(
      document.body.querySelector('input[id$="-pick-options-search"]')
    ).not.toBeNull()
  );
  const search = document.body.querySelector<HTMLInputElement>(
    'input[id$="-pick-options-search"]'
  )!;
  search.value = typed;
  search.dispatchEvent(new Event("input", { bubbles: true }));
  await flushPromises();
  [...document.body.querySelectorAll('li[role="option"]')]
    .find((entry) => entry.querySelector("span")?.textContent === label)!
    .dispatchEvent(new MouseEvent("click", { bubbles: true }));
  await flushPromises();
}

function mountPanel(query: QueryFn, props: Record<string, unknown> = {}) {
  const wrapper = mount(CubePivotPanel, {
    props: {
      root: "Collections",
      panel: pivotPanel(),
      query,
      resolve,
      paths,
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
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    const region = wrapper.find('[role="region"]');
    expect(region.attributes("tabindex")).toBe("0");
    expect(region.attributes("aria-label")).toMatch(/, content$/);
    expect(region.find("table").exists()).toBe(true);
  });

  it("shows the top 10 of the rows and columns, none on both axes, and the totals", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    expect(wrapper.findAll("thead tr:last-child th").map(headName)).toEqual([
      "design",
      "NL",
      "DE",
      "none",
      "Total",
    ]);
    expect(grid(wrapper)).toEqual([
      ["A", "25", "5", "10", "40"],
      ["B", "10", "–", "8", "30"],
      ["C", "10", "10", "2", "20"],
      ["none", "5", "5", "–", "10"],
      ["Total", "50", "20", "20", "100"],
    ]);
    expect(wrapper.text()).not.toContain("Rows within");
  });

  it("loads again from Try again in the error", async () => {
    const cube = fakeCube().query;
    let failing = true;
    const query: QueryFn = async (text, signal) => {
      if (failing) throw new Error("Query timed out after 10 s");
      return cube(text, signal);
    };
    const wrapper = mountPanel(query);
    await flushPromises();
    failing = false;
    await button(wrapper, "Try again").trigger("click");
    await flushPromises();
    expect(wrapper.find('[role="alert"]').exists()).toBe(false);
    expect(wrapper.text()).toContain("Total: 100");
  });

  it("loads again when the root changes", async () => {
    const cube = fakeCube().query;
    const asked: string[] = [];
    const wrapper = mountPanel(async (text, signal) => {
      asked.push(text);
      return cube(text, signal);
    });
    await flushPromises();
    asked.length = 0;
    await wrapper.setProps({ root: "Subpopulations" });
    await flushPromises();
    expect(asked.length).toBeGreaterThan(0);
    expect(asked.every((text) => text.includes("Subpopulations_cube"))).toBe(
      true
    );
  });

  it("selects a row and a column through the label menu", async () => {
    const wrapper = mountPanel(fakeCube().query);
    await flushPromises();
    const pick = async (selector: string) => {
      await wrapper.find(selector).trigger("click");
      await button(wrapper, "Select").trigger("click");
    };
    await pick("tbody th button[aria-haspopup]");
    await pick("thead tr:last-child th:nth-child(3) button");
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
      wrapper.findAll("[aria-haspopup=true]").map((button) => button.text())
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
});

describe("label order", () => {
  const labelCube = () =>
    fakeCube({
      designs: manyDesigns,
      total: 105,
      withValueDesign: 100,
      withValueCountry: 105,
    });
  const labelPanel = () => pivotPanel({ order: "label" });

  it("lists every group in label order with show more, no rest, none last", async () => {
    const { sent, query } = labelCube();
    const wrapper = mountPanel(query, { panel: labelPanel() });
    await flushPromises();
    const names = () => grid(wrapper).map((row) => row[0]);
    expect(names()).toEqual([...letters.slice(0, 10), "none", "Total"]);
    expect(
      sent.some((text) =>
        text.includes("orderby:[{design:{label:ASC,name:ASC}}]")
      )
    ).toBe(true);
    expect(sent.some((text) => text.includes("_count:DESC"))).toBe(false);
    await button(wrapper, "Show more rows").trigger("click");
    await flushPromises();
    expect(names()).toEqual([...letters, "none", "Total"]);
    expect(wrapper.find("button[data-zoom]").exists()).toBe(false);
  });

  it("offers no order when every axis is a year, which stays in value order", async () => {
    const wrapper = mountPanel(labelCube().query, {
      panel: pivotPanel({ rows: [dimension("startDate")], columns: undefined }),
    });
    await flushPromises();
    expect(wrapper.text()).toContain("Total:");
    expect(wrapper.find("[role=combobox][id$=-order]").exists()).toBe(false);
  });

  it("changes the order from the control on the panel", async () => {
    const wrapper = mountPanel(labelCube().query);
    await flushPromises();
    await wrapper
      .findAll("[role=option]")
      .find((option) => option.text() === "Label")!
      .trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([[labelPanel()]]);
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
    const { sent, query } = zoomCube();
    const wrapper = mountPanel(query);
    await flushPromises();
    const rows = grid(wrapper);
    expect(rows.slice(-3).map((row) => [row[0], row.at(-1)])).toEqual([
      ["Other groups", "2"],
      ["none", "5"],
      ["Total", "105"],
    ]);
    await zoomRows(wrapper);
    expect(pagedTo(sent, "design", 10)).toBe(true);
  });

  it("zooms in: the next 10 rows without the earlier groups and none, a caption, totals that sum what is shown, and the singular for 1", async () => {
    const { sent, query } = zoomCube();
    const wrapper = mountPanel(query);
    await flushPromises();
    await zoomRows(wrapper);
    expect(grid(wrapper)).toEqual([
      ["K", "1", "–", "1"],
      ["L", "1", "–", "1"],
      ["Total", "2", "–", "2"],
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
    const base = zoomCube().query;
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
    const { sent, query } = fakeCube({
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
  const table: [string, Partial<PivotPanel>, string][] = [
    ["columns", { columns: dimension("countries") }, "Show more columns"],
    [
      "rows",
      { rows: [dimension("countries")], columns: undefined },
      "Show more rows",
    ],
  ];
  it.each(table)("%s", async (_name, panel, label) => {
    const { sent, query } = fakeCube({ countries: eleven });
    const wrapper = mountPanel(query, { panel: pivotPanel(panel) });
    await flushPromises();
    await button(wrapper, label).trigger("click");
    await flushPromises();
    expect(pagedTo(sent, "countries", 10)).toBe(true);
    expect(wrapper.text()).toContain("none");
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
      (await sampleQuery(`{Collections_cube(filter:${filter}){_count}}`)) as {
        Collections_cube: { _count: number }[];
      }
    ).Collections_cube[0]?._count ?? 0;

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

  it("hides and shows the sub-rows of one row without asking the cube again", async () => {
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

  it("names each level in the header, and adds one from the picker", async () => {
    const { wrapper } = await mountSample({ rows: [dimension("design")] });
    await pickLevel(
      wrapper,
      "Add row level",
      "Subpopulations › Status",
      "subpop"
    );
    expect(wrapper.emitted("update:panel")).toEqual([
      [pivotPanel({ rows: levels, columns: undefined })],
    ]);
  });

  it("titles the panel with the count of the root table grouped by its levels and column", async () => {
    const { wrapper } = await mountSample({ columns: dimension("countries") });
    expect(wrapper.find("h3").text()).toBe(
      "Count of collections grouped by design, subpopulations > status, countries"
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

  it("moves focus to the pencil of the neighbouring level after a removal, with the page's async update", async () => {
    const wrapper = lagging([
      dimension("design"),
      dimension("status"),
      dimension("countries"),
    ]);
    await flushPromises();
    await button(wrapper, "Remove design").trigger("click");
    await later();
    await flushPromises();
    expect(document.activeElement).toBe(
      button(wrapper, "Change status").element
    );
    button(wrapper, "Change status").element.blur();
    await button(wrapper, "Remove countries").trigger("click");
    await later();
    await flushPromises();
    expect(document.activeElement).toBe(
      button(wrapper, "Change status").element
    );
    expect(
      wrapper.findAll("button").some((b) => b.text().startsWith("Remove "))
    ).toBe(false);
  });

  it("changes a level, keeps the levels below it, and focuses its pencil", async () => {
    const wrapper = lagging([
      dimension("design"),
      dimension("status"),
      dimension("countries"),
    ]);
    await flushPromises();
    await pickLevel(
      wrapper,
      "Change status",
      "Subpopulations › Status",
      "subpop"
    );
    await later();
    await flushPromises();
    expect(wrapper.emitted("update:panel")![0]).toEqual([
      pivotPanel({
        rows: [
          dimension("design"),
          dimension("subpopulations", "status"),
          dimension("countries"),
        ],
        columns: undefined,
      }),
    ]);
    expect(document.activeElement).toBe(
      button(wrapper, "Change subpopulations > status").element
    );
  });

  it("refuses a change to a dimension another level already holds", async () => {
    const { wrapper } = await mountSample();
    await pickLevel(
      wrapper,
      "Change design",
      "Subpopulations › Status",
      "subpop"
    );
    expect(wrapper.emitted("update:panel")).toBeUndefined();
    expect(wrapper.text()).toContain("already a row level");
  });

  it("keeps the row levels as rows when the column dimension goes, with the page's async update", async () => {
    const wrapper = lagging([dimension("design"), dimension("status")], {
      columns: dimension("countries"),
    });
    await flushPromises();
    await button(wrapper, "Remove countries").trigger("click");
    await later();
    await flushPromises();
    const top = wrapper.findAll("thead tr")[0]!;
    const bottom = wrapper.findAll("thead tr")[1]!.findAll("th").map(headName);
    expect(top.text()).toContain("Add column");
    expect(top.text()).not.toContain("status");
    expect(bottom.slice(0, 3)).toEqual(["design", "status", "Count"]);
    expect(wrapper.findAll("tbody tr")[0]!.findAll("th")).not.toHaveLength(0);
  });

  it("clears the row selections when level 0 changes, and keeps them when another level does", async () => {
    const wrapper = lagging([dimension("design"), dimension("status")], {
      columns: undefined,
      selected: { rows: ["Cohort"], columns: [] },
    });
    await flushPromises();
    await pickLevel(wrapper, "Change design", "Countries", "countries");
    await later();
    await flushPromises();
    await pickLevel(wrapper, "Change status", "Design", "design");
    const [first, second] = wrapper.emitted("update:panel")!;
    expect((first![0] as PivotPanel).selected.rows).toEqual([]);
    expect((second![0] as PivotPanel).rows).toHaveLength(2);
  });

  it("lets a level be changed to its own path without a refusal", async () => {
    const { wrapper } = await mountSample();
    await pickLevel(wrapper, "Change design", "Design", "design");
    expect(wrapper.emitted("update:panel")).toHaveLength(1);
    expect(wrapper.text()).not.toContain("already a row level");
  });

  it("announces a refusal in a status region", async () => {
    const { wrapper } = await mountSample();
    expect(wrapper.find('[role="status"]').exists()).toBe(true);
    await pickLevel(
      wrapper,
      "Change design",
      "Subpopulations › Status",
      "subpop"
    );
    expect(wrapper.find('[role="status"]').text()).toContain(
      "already a row level"
    );
  });

  it("ignores a second header action while the first one reloads the table", async () => {
    let slow = false;
    const wrapper: VueWrapper = mountPanel(
      (text, signal) =>
        slow
          ? new Promise((done) => setTimeout(done, 150)).then(() =>
              sampleQuery(text)
            )
          : sampleQuery(text),
      {
        panel: pivotPanel({
          rows: [
            dimension("design"),
            dimension("status"),
            dimension("countries"),
          ],
          columns: undefined,
        }),
        "onUpdate:panel": async (panel: PivotPanel) => {
          slow = true;
          await wrapper.setProps({ panel });
        },
      }
    );
    await flushPromises();
    await button(wrapper, "Remove design").trigger("click");
    await new Promise((done) => setTimeout(done, 30));
    expect(
      button(wrapper, "Remove status").attributes("disabled")
    ).toBeDefined();
    await button(wrapper, "Remove status").trigger("click");
    await new Promise((done) => setTimeout(done, 250));
    expect(wrapper.emitted("update:panel")).toHaveLength(1);
  });

  it("changes, adds and removes the column dimension from its header", async () => {
    const wrapper = mountPanel(sampleQuery, {
      panel: pivotPanel({
        rows: [dimension("design")],
        columns: dimension("countries"),
        selected: { rows: [], columns: ["Germany"] },
      }),
    });
    await flushPromises();
    await pickLevel(wrapper, "Change countries", "Status", "status");
    await button(wrapper, "Remove countries").trigger("click");
    const bare = mountPanel(sampleQuery, {
      panel: pivotPanel({ rows: [dimension("design")], columns: undefined }),
    });
    await flushPromises();
    await pickLevel(bare, "Add column", "Countries", "countries");
    const base: Pick<PivotPanel, "rows" | "order"> = {
      rows: [dimension("design")],
      order: "count",
    };
    expect(wrapper.emitted("update:panel")).toEqual([
      [
        pivotPanel({
          ...base,
          columns: dimension("status"),
          selected: { rows: [], columns: [] },
        }),
      ],
      [
        pivotPanel({
          ...base,
          columns: undefined,
          selected: { rows: [], columns: [] },
        }),
      ],
    ]);
    expect(bare.emitted("update:panel")).toEqual([
      [pivotPanel({ ...base, columns: dimension("countries") })],
    ]);
  });

  it("keeps the table aligned while a removed level reloads", async () => {
    let held = false;
    const query: QueryFn = (text) =>
      held ? new Promise(() => {}) : sampleQuery(text);
    const wrapper = mountPanel(query, {
      panel: pivotPanel({ rows: levels, columns: undefined }),
    });
    await flushPromises();
    held = true;
    await wrapper.setProps({
      panel: pivotPanel({ rows: [levels[0]!], columns: undefined }),
    });
    await flushPromises();
    const heads = wrapper
      .findAll("thead tr:last-child th")
      .filter((th) => th.attributes("aria-labelledby"))
      .map(
        (th) =>
          document.getElementById(th.attributes("aria-labelledby")!)!
            .textContent
      );
    const colspans = wrapper
      .findAll("tbody th[colspan]")
      .map((th) => Number(th.attributes("colspan")));
    expect(heads).toEqual(["design", "subpopulations > status"]);
    expect(colspans.length).toBeGreaterThan(0);
    expect(Math.min(...colspans)).toBeGreaterThanOrEqual(1);
    expect(Math.max(...colspans)).toBeLessThanOrEqual(2);
  });

  it("shows a grand total row when there is no column dimension, spanning the level columns", async () => {
    const { wrapper } = await mountSample();
    const total = wrapper.findAll("tbody tr").at(-1)!;
    expect(total.find("th").text()).toBe("Total");
    expect(total.find("th").attributes("colspan")).toBe("2");
    const everything = Number(/Total: (\d+)/.exec(wrapper.text())![1]);
    expect(total.find("td").text()).toMatch(new RegExp(`^${everything}$`));
    expect(
      wrapper.findAll("thead th").filter((th) => th.text() === "Total")
    ).toHaveLength(0);
  });

  it("focuses the pencil of an added level, with the page's async update", async () => {
    const wrapper = lagging([dimension("design")]);
    await flushPromises();
    await pickLevel(
      wrapper,
      "Add row level",
      "Subpopulations › Status",
      "subpop"
    );
    await later();
    await flushPromises();
    expect(document.activeElement).toBe(
      button(wrapper, "Change subpopulations > status").element
    );
  });

  it("removes a level from its header, and keeps the last one", async () => {
    const { wrapper } = await mountSample({
      selected: { rows: ["Cohort"], columns: [] },
    });
    await button(wrapper, "Remove design").trigger("click");
    expect(wrapper.emitted("update:panel")).toEqual([
      [
        pivotPanel({
          rows: [levels[1]!],
          columns: undefined,
          selected: { rows: [], columns: [] },
        }),
      ],
    ]);
    await wrapper.setProps({
      panel: pivotPanel({ rows: [levels[0]!], columns: undefined }),
    });
    await flushPromises();
    expect(
      wrapper.findAll("button").some((b) => b.text().startsWith("Remove "))
    ).toBe(false);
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
      .filter((row) => !row.label.startsWith("none") && !row.control)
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
        '{Collections_cube(filter:{design:{name:{equals:"Cohort"}}}){_count status{name}}}'
      )) as { Collections_cube: { _count: number; status: unknown }[] }
    ).Collections_cube.filter((row) => row.status !== null)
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
      .find((tr) => tr.find("th").text().startsWith("none"));
    const lacking = all - valued;
    expect(lacking).toBeGreaterThan(0);
    expect(none?.findAll("td").at(-1)?.text()).toBe(String(lacking));
  });

  it("refuses a level that is already a row level, with a message", async () => {
    const { wrapper } = await mountSample();
    await pickLevel(wrapper, "Add row level", "Design", "design");
    expect(wrapper.emitted("update:panel")).toBeUndefined();
    expect(wrapper.text()).toContain("already a row level");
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
