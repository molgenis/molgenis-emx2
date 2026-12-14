import { describe, expect, it } from "vitest";
import type { IAxisGroup } from "../../../../app/utils/cube/axis";
import { buildCubeQuery } from "../../../../app/utils/cube/query";
import {
  buildCellQuery,
  cellKey,
  completeCells,
  formatCell,
  nodePaths,
  readCells,
  sumRoots,
} from "../../../../app/utils/cube/pivot";
import * as c from "./fixtures";

const cols = (...path: string[]) => c.resolve(c.dimension(...path));
const NL = '{countries:{name:{equals:"Netherlands"}}}';

describe("sub-row query: where each parent block goes", () => {
  const table: [
    string,
    string[],
    Parameters<typeof buildCubeQuery>[2],
    string
  ][] = [
    [
      "a parent on a root column goes in the top-level filter only",
      ["status"],
      { parents: [{ columns: cols("design"), id: "Parallel" }] },
      '{Collections_cube(filter:{_and:[{design:{name:{equals:"Parallel"}}},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}],limit:11,offset:0){_count status{name label}}}',
    ],
    [
      "a parent below the same list goes in that node's filter only",
      ["subpopulations", "status"],
      {
        parents: [
          {
            columns: cols("subpopulations", "countries"),
            id: "Netherlands",
          },
        ],
      },
      `{Collections_cube(orderby:[{_count:DESC},{subpopulations:{status:{name:ASC}}}],limit:12,offset:0){_count subpopulations(filter:{_and:[{status:{_is_null:false}},${NL}]}){status{name label}}}}`,
    ],
    [
      "a parent below a list the dimension does not use stays at the top, out of that node",
      ["subpopulations", "status"],
      {
        parents: [{ columns: cols("collectionEvents", "status"), id: "Open" }],
      },
      '{Collections_cube(filter:{collectionEvents:{status:{name:{equals:"Open"}}}},orderby:[{_count:DESC},{subpopulations:{status:{name:ASC}}}],limit:12,offset:0){_count subpopulations(filter:{status:{_is_null:false}}){status{name label}}}}',
    ],
    [
      "a none parent filters on null",
      ["status"],
      { parents: [{ columns: cols("design"), id: null }] },
      "{Collections_cube(filter:{_and:[{design:{_is_null:true}},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}],limit:11,offset:0){_count status{name label}}}",
    ],
    [
      "the panel filter and every parent are ANDed in order",
      ["status"],
      {
        filter: { design: { _is_null: false } },
        parents: [
          { columns: cols("design"), id: "A" },
          { columns: cols("countries"), id: "Netherlands" },
        ],
      },
      `{Collections_cube(filter:{_and:[{design:{_is_null:false}},{design:{name:{equals:"A"}}},${NL},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}],limit:11,offset:0){_count status{name label}}}`,
    ],
  ];
  it.each(table)("%s", (_name, path, options, expected) => {
    expect(buildCubeQuery("Collections", cols(...path), options)).toBe(
      expected
    );
  });
});

describe("buildCellQuery", () => {
  const axis = (path: string[], shown: (string | null)[]) => ({
    columns: cols(...path),
    shown,
  });
  const table: [
    string,
    Parameters<typeof buildCellQuery>[1],
    Parameters<typeof buildCellQuery>[2],
    Parameters<typeof buildCellQuery>[3],
    string
  ][] = [
    [
      "shown row and column members go in the top-level filter, grouped by both values",
      axis(["design"], ["A", "B"]),
      axis(["countries"], ["Netherlands", null]),
      {},
      '{Collections_cube(filter:{_and:[{_or:[{design:{name:{equals:"A"}}},{design:{name:{equals:"B"}}}]},{_or:[{countries:{name:{equals:"Netherlands"}}},{countries:{_is_null:true}}]}]}){_count design{name label} countries{name label}}}',
    ],
    [
      "no column dimension: rows only",
      axis(["design"], ["A"]),
      undefined,
      { filter: { status: { _is_null: false } } },
      '{Collections_cube(filter:{_and:[{status:{_is_null:false}},{design:{name:{equals:"A"}}}]}){_count design{name label}}}',
    ],
    [
      "no row dimension: column totals",
      undefined,
      axis(["design"], ["A"]),
      {},
      '{Collections_cube(filter:{design:{name:{equals:"A"}}}){_count design{name label}}}',
    ],
    [
      "a list node gets its own _count and holds its shown members as node filter only, not at the top",
      axis(["subpopulations", "countries"], ["Netherlands"]),
      axis(["design"], ["A"]),
      {},
      `{Collections_cube(filter:{design:{name:{equals:"A"}}}){_count subpopulations(filter:${NL}){_count countries{name label}} design{name label}}}`,
    ],
    [
      "two dimensions through one list share the node and AND their members",
      axis(["subpopulations", "countries"], ["Netherlands"]),
      axis(["subpopulations", "status"], ["Open"]),
      {},
      `{Collections_cube{_count subpopulations(filter:{_and:[${NL},{status:{name:{equals:"Open"}}}]}){_count countries{name label} status{name label}}}}`,
    ],
    [
      "a parent below the same list is held by the node and not repeated at the top",
      axis(["subpopulations", "status"], ["Open"]),
      undefined,
      {
        parents: [
          { columns: cols("subpopulations", "countries"), id: "Netherlands" },
        ],
      },
      `{Collections_cube{_count subpopulations(filter:{_and:[{status:{name:{equals:"Open"}}},${NL}]}){_count status{name label}}}}`,
    ],
    [
      "none on a list-node axis is left out of the node filter, which can only keep members",
      axis(["subpopulations", "countries"], ["Netherlands", null]),
      undefined,
      {},
      `{Collections_cube{_count subpopulations(filter:${NL}){_count countries{name label}}}}`,
    ],
    [
      "none on an axis with no list node is an OR over every step of the path",
      axis(["organisation", "status"], ["A", null]),
      undefined,
      {},
      '{Collections_cube(filter:{_or:[{organisation:{status:{name:{equals:"A"}}}},{_or:[{organisation:{_is_null:true}},{organisation:{status:{_is_null:true}}}]}]}){_count organisation{_count status{name label}}}}',
    ],
    [
      "a year leaf selects its bounds",
      axis(["startDate"], ["2001"]),
      undefined,
      {},
      '{Collections_cube(filter:{startDate:{between:["2001-01-01","2001-12-31"]}}){_count startDate{from to}}}',
    ],
  ];
  it.each(table)("%s", (_name, rows, columns, options, expected) => {
    expect(buildCellQuery("Collections", rows, columns, options)).toBe(
      expected
    );
  });
});

describe("cells", () => {
  const rows = cols("design");
  const columns = cols("subpopulations", "countries");
  const nodes = nodePaths(rows, columns);
  const group = (
    key: string,
    kind: "group" | "rest" | "none",
    id: string | null,
    count: number
  ) => ({ key, label: key, kind, id, count, hidden: false } as IAxisGroup);

  it("labels each distinct non-root node by its table, once", () => {
    expect(nodes).toEqual([
      { path: ["subpopulations"], label: "subpopulations" },
    ]);
    expect(
      nodePaths(columns, cols("subpopulations", "status")).map((n) => n.path)
    ).toEqual([["subpopulations"]]);
  });

  it("shows the root count and each node count, and a dash for no roots", () => {
    const read = readCells(
      [
        {
          _count: 3,
          design: { name: "A" },
          subpopulations: { _count: 4, countries: { name: "NL" } },
        },
      ],
      rows,
      columns,
      nodes
    );
    const cell = read.get(JSON.stringify(["A", "NL"]));
    expect(formatCell(cell, "collections", nodes)).toBe(
      "3 collections · 4 subpopulations"
    );
    expect(formatCell(undefined, "collections", nodes)).toBeNull();
    expect(
      formatCell({ root: 0, parts: [0] }, "collections", nodes)
    ).toBeNull();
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
      rows,
      columns,
      nodes
    );
    expect([...read.keys()]).toEqual([JSON.stringify(["A", "NL"])]);
  });

  const plural: [string, number, string, string][] = [
    ["a count of 1 takes the singular", 1, "collections", "1 collection"],
    ["a count of 2 keeps the label", 2, "collections", "2 collections"],
    ["ies becomes y", 1, "studies", "1 study"],
    [
      "a label of two words singularises the last",
      1,
      "collection events",
      "1 collection event",
    ],
    ["ss stays", 1, "address", "1 address"],
  ];
  it.each(plural)("%s", (_name, root, label, expected) => {
    expect(formatCell({ root, parts: [] }, label, [])).toBe(expected);
  });

  it("sums the roots of the cells shown", () => {
    const a = group("A", "group", "A", 10);
    const b = group("B", "group", "B", 5);
    const n = group("NL", "group", "NL", 9);
    const cells = new Map([
      [cellKey(a, n), { root: 4, parts: [] }],
      [cellKey(b, n), { root: 3, parts: [] }],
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
    const known = new Map([
      [JSON.stringify(["A", "NL"]), { root: 4, parts: [] }],
    ]);
    const cells = completeCells(rowGroups, columnGroups, known);
    const at = (r: number, c: number) =>
      cells.get(cellKey(rowGroups[r]!, columnGroups[c]!))?.root;
    expect([at(0, 0), at(0, 1), at(1, 0), at(1, 1)]).toEqual([4, 6, 5, 1]);
  });
});
