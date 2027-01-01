import { describe, expect, it } from "vitest";
import {
  canSelect,
  groupByRows,
  isPicked,
  planAxis,
  readLevel,
  REST_LABEL,
  type IAxis,
  type IAxisGroup,
  type PageCache,
} from "../../../../app/utils/dashboard/axis";
import { buildGroupByQuery } from "../../../../app/utils/dashboard/query";
import type { IGroupByRow } from "../../../../types/dashboard";
import * as c from "./fixtures";

const cols = (...path: string[]) => c.resolve(c.dimension(...path));
const ordered = (...path: string[]) => {
  const columns = cols(...path);
  return [...columns.slice(0, -1), c.withOrder(columns.at(-1)!)];
};
const spec = (path: string[]) => ({
  root: "Collections",
  columns: cols(...path),
});

const rows = (field: string, prefix: string, counts: number[]): IGroupByRow[] =>
  counts.map((count, i) => ({
    _count: count,
    [field]: { name: `${prefix}${i + 1}` },
  }));
const groupBy = (list: IGroupByRow[]) => ({ Collections_groupBy: list });
const count = (n: number) => groupBy([{ _count: n }]);

const pageA = rows("status", "A", [30, 25, 20, 15, 10, 8, 6, 4, 2, 1]);
const pageB = rows("status", "B", [9, 8, 7, 6, 5, 4, 3, 2, 1, 1]);
const lookAhead = rows("status", "Next", [1]);

function read(
  path: string[],
  offset: number,
  responses: Record<string, unknown>,
  cache: PageCache = new Map()
): IAxis {
  return planAxis(spec(path), offset, cache).read(responses);
}

const summary = (axis: IAxis) =>
  axis.groups.map((g) => [g.kind, g.label, g.count, g.hidden]);

describe("which queries an axis needs", () => {
  const table: [string, string[], number, number[], string[]][] = [
    [
      "first page: total, with-value, page 0",
      ["status"],
      0,
      [],
      ["total", "withValue", "page0"],
    ],
    [
      "a later page asks every earlier page it does not hold",
      ["status"],
      20,
      [],
      ["total", "withValue", "page0", "page10", "page20"],
    ],
    [
      "earlier pages come from the cache",
      ["status"],
      20,
      [0, 10],
      ["total", "withValue", "page20"],
    ],
    [
      "years need no total and no with-value, and have one page",
      ["startDate"],
      20,
      [],
      ["page0"],
    ],
  ];
  it.each(table)("%s", (_name, path, offset, cached, expected) => {
    const cache: PageCache = new Map();
    for (const pageOffset of cached) {
      const text = buildGroupByQuery("Collections", cols(...path), {
        offset: pageOffset,
      });
      cache.set(text, { rows: [], more: false });
    }
    expect(Object.keys(planAxis(spec(path), offset, cache).queries)).toEqual(
      expected
    );
  });

  it("counts the roots with a value, with the scalar operator for a scalar leaf below a list", () => {
    const { queries } = planAxis(
      spec(["collectionEvents", "multipleEntries"]),
      0,
      new Map()
    );
    expect(queries.withValue).toBe(
      "{Collections_groupBy(filter:{collectionEvents:{multipleEntries:{is_null:false}}}){_count}}"
    );
  });
});

describe("a dimension that splits the roots", () => {
  const first = { total: 200, withValue: 180 };
  const respond = (pages: IGroupByRow[][], totals = first) => ({
    total: count(totals.total),
    withValue: count(totals.withValue),
    ...Object.fromEntries(pages.map((p, i) => [`page${i * 10}`, groupBy(p)])),
  });

  const table: [
    string,
    number,
    IGroupByRow[][],
    { total: number; withValue: number },
    unknown[][],
    number | null
  ][] = [
    [
      "first page: top 10, the rest, then none, summing to the total",
      0,
      [[...pageA, ...lookAhead]],
      first,
      [
        ...pageA.map((r) => [
          "group",
          (r.status as { name: string }).name,
          r._count,
          false,
        ]),
        ["rest", REST_LABEL, 59, false],
        ["none", "<empty>", 20, false],
      ],
      null,
    ],
    [
      "a rest page keeps the earlier groups and none out of sight, and holds the next 10 and what remains",
      10,
      [pageA, [...pageB, ...lookAhead]],
      first,
      [
        ...pageA.map((r) => [
          "group",
          (r.status as { name: string }).name,
          r._count,
          true,
        ]),
        ...pageB.map((r) => [
          "group",
          (r.status as { name: string }).name,
          r._count,
          false,
        ]),
        ["rest", REST_LABEL, 13, false],
        ["none", "<empty>", 20, true],
      ],
      59,
    ],
    [
      "a short last page has no rest",
      10,
      [pageA, rows("status", "B", [9, 3])],
      first,
      [
        ...pageA.map((r) => [
          "group",
          (r.status as { name: string }).name,
          r._count,
          true,
        ]),
        ["group", "B1", 9, false],
        ["group", "B2", 3, false],
        ["none", "<empty>", 20, true],
      ],
      59,
    ],
    [
      "a full page with nothing behind it has no rest, even when the counts leave one",
      0,
      [pageA],
      first,
      [
        ...pageA.map((r) => [
          "group",
          (r.status as { name: string }).name,
          r._count,
          false,
        ]),
        ["none", "<empty>", 20, false],
      ],
      null,
    ],
    [
      "no rest and no none when they are 0",
      0,
      [pageA],
      { total: 121, withValue: 121 },
      pageA.map((r) => [
        "group",
        (r.status as { name: string }).name,
        r._count,
        false,
      ]),
      null,
    ],
    [
      "an empty groupBy has no groups",
      0,
      [[]],
      { total: 0, withValue: 0 },
      [],
      null,
    ],
  ];
  it.each(table)("%s", (_name, offset, pages, totals, expected, whole) => {
    const axis = read(["status"], offset, respond(pages, totals));
    expect(summary(axis)).toEqual(expected);
    expect(axis.whole).toBe(whole);
    expect(axis.hasMore).toBe(false);
  });

  it("gives the rest a suffix only when a group already has its name", () => {
    const clash = [
      { _count: 5, status: { name: REST_LABEL } },
      ...rows("status", "A", [4, 3, 2, 1, 1, 1, 1, 1, 1]),
      ...lookAhead,
    ];
    const axis = read(
      ["status"],
      0,
      respond([clash], { total: 30, withValue: 30 })
    );
    expect(axis.groups.find((g) => g.kind === "rest")?.key).toBe(
      `${REST_LABEL} (2)`
    );
    expect(axis.groups.filter((g) => g.label === REST_LABEL)).toHaveLength(1);
  });

  it("caches each page it reads, so the next read needs no request", () => {
    const cache: PageCache = new Map();
    read(["status"], 0, respond([[...pageA, ...lookAhead]]), cache);
    const plan = planAxis(spec(["status"]), 10, cache);
    expect(Object.keys(plan.queries)).toEqual(["total", "withValue", "page10"]);
    const axis = plan.read({
      total: count(200),
      withValue: count(180),
      page10: groupBy(pageB),
    });
    expect(
      axis.groups.filter((g) => !g.hidden && g.kind === "group")
    ).toHaveLength(10);
  });
});

describe("a dimension whose groups overlap", () => {
  const countries = (counts: number[]) => rows("countries", "Land ", counts);
  const ten = countries([40, 30, 20, 15, 12, 10, 8, 6, 4, 3]);
  const respond = (pages: IGroupByRow[][], withValue = 80) => ({
    total: count(100),
    withValue: count(withValue),
    ...Object.fromEntries(pages.map((p, i) => [`page${i * 10}`, groupBy(p)])),
  });

  const table: [string, number, IGroupByRow[][], number, number, boolean][] = [
    [
      "a look-ahead row offers show more",
      0,
      [[...ten, ...countries([2])]],
      80,
      11,
      true,
    ],
    [
      "exactly 10 groups offer no show more, so the next page cannot be empty",
      0,
      [ten],
      80,
      11,
      false,
    ],
    [
      "pages keep the earlier groups and stop after a short page",
      10,
      [ten, countries([2, 1])],
      80,
      13,
      false,
    ],
    ["no none when every root has a value", 0, [ten], 100, 10, false],
  ];
  it.each(table)("%s", (_name, offset, pages, withValue, shown, hasMore) => {
    const axis = read(["countries"], offset, respond(pages, withValue));
    expect(axis.groups).toHaveLength(shown);
    expect(axis.hasMore).toBe(hasMore);
    expect(axis.whole).toBeNull();
    expect(axis.groups.some((g) => g.kind === "rest")).toBe(false);
    expect(axis.groups.some((g) => g.hidden)).toBe(false);
  });

  it("puts none last with the roots that have no value, and lets it be selected on a leaf list", () => {
    const none = read(["countries"], 0, respond([ten])).groups.at(-1);
    expect(none).toMatchObject({ kind: "none", count: 20, selectable: true });
  });
});

describe("a list above the leaf", () => {
  const real = Array.from({ length: 30 }, (_, i) => ({
    _count: 100 - i,
    subpopulations: { countries: { name: `Land ${i + 1}` } },
  }));
  const withNull = (n: number): IGroupByRow[] => {
    const list: IGroupByRow[] = [...real];
    list.splice(3, 0, { _count: 99, subpopulations: null });
    return list.slice(0, n);
  };
  const path = ["subpopulations", "countries"];
  const respond = (offset: number) => ({
    total: count(100),
    withValue: count(70),
    page0: groupBy(withNull(12)),
    ...(offset > 0 ? { page10: groupBy(withNull(22)) } : {}),
  });

  it("drops the null group and reads exactly 10 real groups per page", () => {
    const axis = read(path, 0, respond(0));
    expect(
      axis.groups.filter((g) => g.kind === "group").map((g) => g.label)
    ).toEqual(real.slice(0, 10).map((_, i) => `Land ${i + 1}`));
    expect(axis.hasMore).toBe(true);
  });

  it("slices the second page from the cumulative response", () => {
    const axis = read(path, 10, respond(10));
    expect(
      axis.groups.filter((g) => g.kind === "group").map((g) => g.label)
    ).toEqual(real.slice(0, 20).map((_, i) => `Land ${i + 1}`));
  });

  it("shows none, but a filter cannot say that a list holds no value, so it is not selectable", () => {
    const none = read(path, 0, respond(0)).groups.at(-1) as IAxisGroup;
    expect(none).toMatchObject({ kind: "none", count: 30, selectable: false });
    expect(canSelect(none)).toBe(false);
  });
});

describe("term order", () => {
  const labelSpec = (path: string[]) => ({
    ...spec(path),
    columns: ordered(...path),
  });
  const respond = (pages: IGroupByRow[][], withValue: number) => ({
    total: count(100),
    withValue: count(withValue),
    ...Object.fromEntries(pages.map((p, i) => [`page${i * 10}`, groupBy(p)])),
  });

  it("asks for each page ordered by term order, never by count", () => {
    const { queries } = planAxis(labelSpec(["status"]), 10, new Map());
    expect(Object.keys(queries)).toEqual([
      "total",
      "withValue",
      "page0",
      "page10",
    ]);
    expect(queries.page10).toBe(
      buildGroupByQuery("Collections", ordered("status"), { offset: 10 })
    );
    expect(queries.page0).not.toContain("_count:DESC");
  });

  it("on a dimension that splits the roots has no rest and no zoom: every page stays, then show more and none last", () => {
    const axis = planAxis(labelSpec(["status"]), 10, new Map()).read(
      respond([pageA, [...pageB, ...lookAhead]], 80)
    );
    expect(axis.groups.map((g) => g.kind)).toEqual([
      ...Array(20).fill("group"),
      "none",
    ]);
    expect(axis.groups.some((g) => g.hidden)).toBe(false);
    expect(axis.groups.at(-1)).toMatchObject({ count: 20 });
    expect(axis.hasMore).toBe(true);
    expect(axis.whole).toBeNull();
  });

  it("offers no show more after a short page", () => {
    const axis = planAxis(labelSpec(["status"]), 0, new Map()).read(
      respond([pageA], 100)
    );
    expect(axis.hasMore).toBe(false);
    expect(axis.groups).toHaveLength(10);
  });
});

describe("years", () => {
  const year = (y: number, n: number): IGroupByRow => ({
    _count: n,
    startDate: { name: `${y}-01-01,${y + 1}-01-01`, label: `${y}` },
  });
  it("lists every year in the response, the null group as none, with no totals read", () => {
    const axis = read(["startDate"], 0, {
      page0: groupBy([
        year(2001, 5),
        year(2002, 7),
        { _count: 2, startDate: null },
      ]),
    });
    expect(summary(axis)).toEqual([
      ["group", "2001", 5, false],
      ["group", "2002", 7, false],
      ["none", "<empty>", 2, false],
    ]);
    expect(axis.hasMore).toBe(false);
    expect(axis.whole).toBeNull();
  });
});

describe("years and bins with dropNone", () => {
  const participants = (from: string, n: number): IGroupByRow => ({
    _count: n,
    participants: { name: from, label: "x" },
  });
  it("leaves the group with no value out of an axis that lists every bin", () => {
    const responses = {
      page0: groupBy([
        participants("100,1000", 5),
        { _count: 2, participants: null },
        { _count: 3 },
      ]),
    };
    const shown = planAxis(
      { ...spec(["participants"]), dropNone: true },
      0,
      new Map()
    ).read(responses);
    expect(summary(shown)).toEqual([["group", "100 to 1,000", 5, false]]);
    expect(summary(read(["participants"], 0, responses)).at(-1)).toEqual([
      "none",
      "<empty>",
      5,
      false,
    ]);
  });

  it("does the same for a level under a parent", () => {
    const pairs = [
      { _count: 4, design: { name: "A" }, participants: { name: ",100" } },
      { _count: 1, design: { name: "A" } },
    ];
    const spec = (dropNone: boolean) => ({
      columns: cols("participants"),
      above: [cols("design")],
      offsets: {},
      dropNone,
    });
    const parents = [{ at: ["A"], count: 5 }];
    const labelsOf = (hide: boolean) =>
      readLevel(spec(hide), parents, pairs, [])
        .get(JSON.stringify(["A"]))
        ?.groups.map((g) => g.label);
    expect(labelsOf(false)).toEqual(["under 100", "<empty>"]);
    expect(labelsOf(true)).toEqual(["under 100"]);
  });
});

describe("reading a response", () => {
  it("refuses a response with no groupBy list and says where to look", () => {
    expect(() => groupByRows({ data: 1 }, "Collections")).toThrow(
      /holds no Collections_groupBy list.*panel settings.*Show query/
    );
  });
});

describe("picking", () => {
  const group = (kind: "group" | "rest" | "none", extra = {}) =>
    ({
      key: kind,
      label: kind,
      count: 1,
      hidden: false,
      kind,
      ...extra,
    } as IAxisGroup);
  const table: [string, IAxisGroup, (string | null)[], boolean, boolean][] = [
    [
      "a group is picked by its id",
      group("group", { id: "A" }),
      ["A"],
      true,
      true,
    ],
    [
      "none is picked by null",
      group("none", { id: null, selectable: true }),
      [null],
      true,
      true,
    ],
    [
      "the rest is never picked, even when none is",
      group("rest"),
      [null],
      false,
      false,
    ],
    [
      "none on a list path cannot be selected",
      group("none", { id: null, selectable: false }),
      [],
      false,
      false,
    ],
  ];
  it.each(table)("%s", (_name, entry, ids, picked, selectable) => {
    expect(isPicked(entry, ids)).toBe(picked);
    expect(canSelect(entry)).toBe(selectable);
  });
});

describe("the groups of a level under each parent", () => {
  const A = JSON.stringify(["A"]);
  const B = JSON.stringify(["B"]);
  const level = (
    path: string[],
    term = false,
    offsets: Record<string, number> = {}
  ) => ({
    columns: term ? ordered(...path) : cols(...path),
    above: [cols("design")],
    offsets,
  });
  const pair = (parent: string, name: string, count: number): IGroupByRow => ({
    _count: count,
    design: { name: parent },
    status: { name },
  });
  const counts = [20, 18, 15, 12, 10, 8, 6, 4, 3, 2, 1, 1];
  const twelve = counts.map((n, i) => pair("A", `S${i + 1}`, n));
  const twelveB = counts.map((n, i) => pair("B", `T${i + 1}`, n));
  const labels = (axis: IAxis | undefined) => axis?.groups.map((g) => g.label);
  const visible = (axis: IAxis | undefined) =>
    axis?.groups
      .filter((g) => !g.hidden)
      .map((g) => [g.kind, g.label, g.count]);
  const named = (rows: IGroupByRow[]) =>
    rows.map((r) => (r.status as { name: string }).name);

  it("takes the top 10 per parent, with the rest and none from the parent's own count", () => {
    const parents = [
      { at: ["A"], count: 105 },
      { at: ["B"], count: 9 },
    ];
    const axes = readLevel(
      level(["status"]),
      parents,
      [
        ...twelve.slice(0, 6),
        pair("B", "X", 4),
        ...twelve.slice(6),
        pair("B", "Y", 3),
      ],
      []
    );
    expect(visible(axes.get(A))).toEqual([
      ...twelve.slice(0, 10).map((r, i) => ["group", `S${i + 1}`, r._count]),
      ["rest", REST_LABEL, 2],
      ["none", "<empty>", 5],
    ]);
    expect(visible(axes.get(B))).toEqual([
      ["group", "X", 4],
      ["group", "Y", 3],
      ["none", "<empty>", 2],
    ]);
    expect(axes.get(A)?.hasMore).toBe(false);
  });

  it("zooms into the rest of one parent, keeps its siblings, and has a whole to go back from", () => {
    const parents = [
      { at: ["A"], count: 105 },
      { at: ["B"], count: 105 },
    ];
    const axes = readLevel(
      level(["status"], false, { [A]: 10 }),
      parents,
      [...twelve, ...twelveB],
      []
    );
    expect(visible(axes.get(A))).toEqual([
      ["group", "S11", 1],
      ["group", "S12", 1],
    ]);
    expect(axes.get(A)?.whole).toBe(2);
    expect(visible(axes.get(B))).toEqual([
      ...counts.slice(0, 10).map((n, i) => ["group", `T${i + 1}`, n]),
      ["rest", REST_LABEL, 2],
      ["none", "<empty>", 5],
    ]);
    expect(axes.get(B)?.whole).toBeNull();
  });

  it("with term order shows 10 at a time with show more, per parent, no rest, and none last", () => {
    const parents = [
      { at: ["A"], count: 105 },
      { at: ["B"], count: 105 },
    ];
    const rows = [...twelve, ...twelveB];
    const first = readLevel(level(["status"], true), parents, rows, []);
    expect(labels(first.get(A))).toEqual([
      ...named(twelve).slice(0, 10),
      "<empty>",
    ]);
    expect(first.get(A)?.hasMore).toBe(true);
    const more = readLevel(
      level(["status"], true, { [A]: 10 }),
      parents,
      rows,
      []
    );
    expect(more.get(A)?.groups).toHaveLength(13);
    expect(more.get(A)?.hasMore).toBe(false);
    expect(more.get(B)?.groups).toHaveLength(11);
    expect(more.get(B)?.hasMore).toBe(true);
  });

  it("counts none under a list from the roots with a value under that parent, and has no rest", () => {
    const parents = [{ at: ["A"], count: 30 }];
    const listed = twelve.map((row, i) => ({
      _count: 12 - i,
      design: { name: "A" },
      subpopulations: { status: { name: `L${i + 1}` } },
      status: row.status,
    }));
    const axes = readLevel(
      level(["subpopulations", "status"]),
      parents,
      [...listed, { _count: 5, design: { name: "A" }, subpopulations: null }],
      [{ _count: 20, design: { name: "A" } }]
    );
    const axis = axes.get(A);
    expect(visible(axis)?.slice(-2)).toEqual([
      ["group", "L10", 3],
      ["none", "<empty>", 10],
    ]);
    expect(axis?.hasMore).toBe(true);
  });

  it("gives a parent with no pairs an empty axis", () => {
    const axes = readLevel(
      level(["status"]),
      [{ at: ["Z"], count: 4 }],
      twelve,
      []
    );
    expect(visible(axes.get(JSON.stringify(["Z"])))).toEqual([
      ["none", "<empty>", 4],
    ]);
  });
});
