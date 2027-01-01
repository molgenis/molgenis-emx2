import { describe, expect, it } from "vitest";
import type { IAxisGroup } from "../../../../app/utils/dashboard/axis";
import {
  buildCellQuery,
  cellKey,
  completeCells,
  formatCount,
  type IPivotAxis,
  readCells,
  sumRoots,
} from "../../../../app/utils/dashboard/pivot";
import * as c from "./fixtures";

const cols = (...path: string[]) => c.resolve(c.dimension(...path));
const NL = '{countries:{name:{equals:"Netherlands"}}}';

const axis = (
  path: string[],
  shown?: (string | null)[],
  valued?: boolean
): IPivotAxis =>
  shown
    ? { kind: "shown", columns: cols(...path), shown }
    : { kind: valued ? "valued" : "groups", columns: cols(...path) };

describe("buildCellQuery for a level: one query groups by the level and every level above", () => {
  const table: [
    string,
    Parameters<typeof buildCellQuery>[1],
    Parameters<typeof buildCellQuery>[2],
    string
  ][] = [
    [
      "a parent on a root column goes in the top-level filter only, and the level asks for a value",
      [axis(["design"], ["Parallel"]), axis(["status"])],
      { order: "count" },
      '{Collections_groupBy(filter:{_and:[{design:{name:{equals:"Parallel"}}},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}]){_count design{name label} status{name label}}}',
    ],
    [
      "a parent below the same list goes in that node's filter only, ANDed with the level's value test",
      [
        axis(["subpopulations", "countries"], ["Netherlands"]),
        axis(["subpopulations", "status"]),
      ],
      { order: "count" },
      `{Collections_groupBy(filter:{subpopulations:{status:{_is_null:false}}},orderby:[{_count:DESC},{subpopulations:{status:{name:ASC}}}]){_count subpopulations(filter:{_and:[${NL},{status:{_is_null:false}}]}){countries{name label} status{name label}}}}`,
    ],
    [
      "a parent on a list the level does not use is held by its own node, not at the top",
      [
        axis(["collectionEvents", "status"], ["Open"]),
        axis(["subpopulations", "status"]),
      ],
      { order: "count" },
      '{Collections_groupBy(filter:{subpopulations:{status:{_is_null:false}}},orderby:[{_count:DESC},{subpopulations:{status:{name:ASC}}}]){_count collectionEvents(filter:{status:{name:{equals:"Open"}}}){status{name label}} subpopulations(filter:{status:{_is_null:false}}){status{name label}}}}',
    ],
    [
      "a none parent filters on null",
      [axis(["design"], [null]), axis(["status"])],
      { order: "count" },
      "{Collections_groupBy(filter:{_and:[{design:{_is_null:true}},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}]){_count design{name label} status{name label}}}",
    ],
    [
      "label order sorts by the level alone",
      [axis(["design"], ["A"]), axis(["status"])],
      { order: "label" },
      '{Collections_groupBy(filter:{_and:[{design:{name:{equals:"A"}}},{status:{_is_null:false}}]},orderby:[{status:{label:ASC,name:ASC}}]){_count design{name label} status{name label}}}',
    ],
    [
      "ontology order sorts the level that carries order by it, and selects it",
      [
        axis(["design"], ["A"]),
        {
          kind: "groups",
          columns: [c.withOrder(c.columnsOf.status!)],
        },
      ],
      { order: "ontology" },
      '{Collections_groupBy(filter:{_and:[{design:{name:{equals:"A"}}},{status:{_is_null:false}}]},orderby:[{status:{order:ASC,label:ASC,name:ASC}}]){_count design{name label} status{name label order}}}',
    ],
    [
      "a year level asks for no value test and no order",
      [axis(["design"], ["A"]), axis(["startDate"])],
      { order: "count" },
      '{Collections_groupBy(filter:{design:{name:{equals:"A"}}}){_count design{name label} startDate{name label}}}',
    ],
    [
      "an ungrouped level counts the roots with a value under each parent, with no node of its own",
      [
        axis(["design"], ["A"]),
        axis(["subpopulations", "status"], undefined, true),
      ],
      {},
      '{Collections_groupBy(filter:{_and:[{design:{name:{equals:"A"}}},{subpopulations:{status:{_is_null:false}}}]}){_count design{name label}}}',
    ],
    [
      "an ungrouped level below a list a parent holds asks for the value in the same member",
      [
        axis(["subpopulations", "countries"], ["Netherlands"]),
        axis(["subpopulations", "status"], undefined, true),
      ],
      {},
      `{Collections_groupBy(filter:{subpopulations:{status:{_is_null:false}}}){_count subpopulations(filter:{_and:[${NL},{status:{_is_null:false}}]}){countries{name label}}}}`,
    ],
  ];
  it.each(table)("%s", (_name, axes, options, expected) => {
    expect(buildCellQuery("Collections", axes, options)).toBe(expected);
  });
});

describe("buildCellQuery", () => {
  const table: [
    string,
    Parameters<typeof buildCellQuery>[1],
    Parameters<typeof buildCellQuery>[2],
    string
  ][] = [
    [
      "shown row and column members go in the top-level filter, grouped by both values",
      [
        axis(["design"], ["A", "B"]),
        axis(["countries"], ["Netherlands", null]),
      ],
      {},
      '{Collections_groupBy(filter:{_and:[{_or:[{design:{name:{equals:"A"}}},{design:{name:{equals:"B"}}}]},{_or:[{countries:{name:{equals:"Netherlands"}}},{countries:{_is_null:true}}]}]}){_count design{name label} countries{name label}}}',
    ],
    [
      "no column dimension: rows only",
      [axis(["design"], ["A"])],
      { filter: { status: { _is_null: false } } },
      '{Collections_groupBy(filter:{_and:[{status:{_is_null:false}},{design:{name:{equals:"A"}}}]}){_count design{name label}}}',
    ],
    [
      "a list node holds its shown members as node filter only, not at the top",
      [
        axis(["subpopulations", "countries"], ["Netherlands"]),
        axis(["design"], ["A"]),
      ],
      {},
      `{Collections_groupBy(filter:{design:{name:{equals:"A"}}}){_count subpopulations(filter:${NL}){countries{name label}} design{name label}}}`,
    ],
    [
      "two dimensions through one list share the node and AND their members",
      [
        axis(["subpopulations", "countries"], ["Netherlands"]),
        axis(["subpopulations", "status"], ["Open"]),
      ],
      {},
      `{Collections_groupBy{_count subpopulations(filter:{_and:[${NL},{status:{name:{equals:"Open"}}}]}){countries{name label} status{name label}}}}`,
    ],
    [
      "none on a list-node axis is left out of the node filter, which can only keep members",
      [axis(["subpopulations", "countries"], ["Netherlands", null])],
      {},
      `{Collections_groupBy{_count subpopulations(filter:${NL}){countries{name label}}}}`,
    ],
    [
      "none on an axis with no list node is an OR over every step of the path",
      [axis(["organisation", "status"], ["A", null])],
      {},
      '{Collections_groupBy(filter:{_or:[{organisation:{status:{name:{equals:"A"}}}},{_or:[{organisation:{_is_null:true}},{organisation:{status:{_is_null:true}}}]}]}){_count organisation{status{name label}}}}',
    ],
    [
      "a year leaf selects its bin by name",
      [axis(["startDate"], ["2001-01-01,2002-01-01"])],
      {},
      '{Collections_groupBy(filter:{startDate:{in_bin:["2001-01-01,2002-01-01"]}}){_count startDate{name label}}}',
    ],
  ];
  it.each(table)("%s", (_name, axes, options, expected) => {
    expect(buildCellQuery("Collections", axes, options)).toBe(expected);
  });
});

describe("cells", () => {
  it("adds the counts of rows that are empty at different depths into one cell", () => {
    const read = readCells(
      [
        { _count: 21, design: { name: "A" }, organisation: {} },
        { _count: 81, design: { name: "A" } },
      ],
      [rows, cols("organisation", "status")],
      undefined
    );
    expect(
      read.get(JSON.stringify(["A"]))?.get(JSON.stringify([null, "all"]))
    ).toBe(102);
  });

  it("files the cells of every level under the parent row they belong to", () => {
    const sub = cols("subpopulations", "countries");
    const read = readCells(
      [
        {
          _count: 3,
          design: { name: "A" },
          subpopulations: { countries: { name: "NL" } },
          countries: { name: "DE" },
        },
        {
          _count: 2,
          design: { name: "B" },
          subpopulations: { countries: { name: "NL" } },
          countries: { name: "DE" },
        },
      ],
      [rows, sub],
      cols("countries")
    );
    expect([...read.keys()]).toEqual([
      JSON.stringify(["A"]),
      JSON.stringify(["B"]),
    ]);
    expect(
      read.get(JSON.stringify(["B"]))?.get(JSON.stringify(["NL", "DE"]))
    ).toBe(2);
  });

  const rows = cols("design");
  const columns = cols("subpopulations", "countries");
  const group = (
    key: string,
    kind: "group" | "rest" | "none",
    id: string | null,
    count: number
  ) => ({ key, label: key, kind, id, count, hidden: false } as IAxisGroup);

  it("reads the root count of a cell, ignoring the counts of nodes, and shows a dash for no roots", () => {
    const read = readCells(
      [
        {
          _count: 3,
          design: { name: "A" },
          subpopulations: { _count: 4, countries: { name: "NL" } },
        },
      ],
      [rows],
      columns
    );
    const cell = read.get("[]")?.get(JSON.stringify(["A", "NL"]));
    expect(formatCount(cell)).toBe("3");
    expect(formatCount(undefined)).toBeNull();
    expect(formatCount(0)).toBeNull();
  });

  it("ignores the null group of a list-node axis, which counts roots whose members were filtered out", () => {
    const read = readCells(
      [
        {
          _count: 7,
          design: { name: "A" },
          subpopulations: null,
          countries: undefined,
        },
        {
          _count: 3,
          design: { name: "A" },
          subpopulations: { _count: 4, countries: { name: "NL" } },
        },
      ],
      [rows],
      columns
    );
    expect([...(read.get("[]")?.keys() ?? [])]).toEqual([
      JSON.stringify(["A", "NL"]),
    ]);
  });

  it("sums the roots of the cells shown", () => {
    const a = group("A", "group", "A", 10);
    const b = group("B", "group", "B", 5);
    const n = group("NL", "group", "NL", 9);
    const cells = new Map([
      [cellKey(a, n), 4],
      [cellKey(b, n), 3],
    ]);
    expect(sumRoots(cells, [a, b], [n])).toBe(7);
    expect(sumRoots(cells, [a], [n])).toBe(4);
  });

  it("computes the rest row and the rest column from the totals", () => {
    const rowGroups = [
      group("A", "group", "A", 10),
      group("rest", "rest", null, 6),
    ];
    const columnGroups = [
      group("NL", "group", "NL", 9),
      group("rest", "rest", null, 7),
    ];
    const known = new Map([[JSON.stringify(["A", "NL"]), 4]]);
    const cells = completeCells(rowGroups, columnGroups, known);
    const at = (r: number, c: number) =>
      cells.get(cellKey(rowGroups[r]!, columnGroups[c]!));
    expect([at(0, 0), at(0, 1), at(1, 0), at(1, 1)]).toEqual([4, 6, 5, 1]);
  });
});
