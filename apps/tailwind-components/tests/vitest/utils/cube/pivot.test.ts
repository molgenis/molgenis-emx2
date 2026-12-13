import { describe, expect, it } from "vitest";
import { buildCubeQuery } from "../../../../app/utils/cube/query";
import {
  buildAxis,
  buildCellQuery,
  cellKey,
  completeCells,
  formatCell,
  nodePaths,
  readCells,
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
      '{Collections_cube(filter:{_and:[{design:{name:{equals:"Parallel"}}},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}],limit:10,offset:0){_count status{name}}}',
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
      `{Collections_cube(orderby:[{_count:DESC},{subpopulations:{status:{name:ASC}}}],limit:11,offset:0){_count subpopulations(filter:{_and:[{status:{_is_null:false}},${NL}]}){status{name}}}}`,
    ],
    [
      "a parent below a list the dimension does not use stays at the top, out of that node",
      ["subpopulations", "status"],
      {
        parents: [{ columns: cols("collectionEvents", "status"), id: "Open" }],
      },
      '{Collections_cube(filter:{collectionEvents:{status:{name:{equals:"Open"}}}},orderby:[{_count:DESC},{subpopulations:{status:{name:ASC}}}],limit:11,offset:0){_count subpopulations(filter:{status:{_is_null:false}}){status{name}}}}',
    ],
    [
      "a none parent filters on null",
      ["status"],
      { parents: [{ columns: cols("design"), id: null }] },
      "{Collections_cube(filter:{_and:[{design:{_is_null:true}},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}],limit:10,offset:0){_count status{name}}}",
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
      `{Collections_cube(filter:{_and:[{design:{_is_null:false}},{design:{name:{equals:"A"}}},${NL},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}],limit:10,offset:0){_count status{name}}}`,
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
      '{Collections_cube(filter:{_and:[{_or:[{design:{name:{equals:"A"}}},{design:{name:{equals:"B"}}}]},{_or:[{countries:{name:{equals:"Netherlands"}}},{countries:{_is_null:true}}]}]}){_count design{name} countries{name}}}',
    ],
    [
      "no column dimension: rows only",
      axis(["design"], ["A"]),
      undefined,
      { filter: { status: { _is_null: false } } },
      '{Collections_cube(filter:{_and:[{status:{_is_null:false}},{design:{name:{equals:"A"}}}]}){_count design{name}}}',
    ],
    [
      "no row dimension: column totals",
      undefined,
      axis(["design"], ["A"]),
      {},
      '{Collections_cube(filter:{design:{name:{equals:"A"}}}){_count design{name}}}',
    ],
    [
      "a list node gets its own _count and holds its shown members as node filter only, not at the top",
      axis(["subpopulations", "countries"], ["Netherlands"]),
      axis(["design"], ["A"]),
      {},
      `{Collections_cube(filter:{design:{name:{equals:"A"}}}){_count subpopulations(filter:${NL}){_count countries{name}} design{name}}}`,
    ],
    [
      "two dimensions through one list share the node and AND their members",
      axis(["subpopulations", "countries"], ["Netherlands"]),
      axis(["subpopulations", "status"], ["Open"]),
      {},
      `{Collections_cube{_count subpopulations(filter:{_and:[${NL},{status:{name:{equals:"Open"}}}]}){_count countries{name} status{name}}}}`,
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
      `{Collections_cube{_count subpopulations(filter:{_and:[{status:{name:{equals:"Open"}}},${NL}]}){_count status{name}}}}`,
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

describe("axis groups", () => {
  const top = [
    { _count: 5, design: { name: "A" } },
    { _count: 3, design: { name: "B" } },
  ];
  it("adds the rest and none for a dimension that splits the roots", () => {
    const groups = buildAxis(cols("design"), [top], 20, 15);
    expect(groups.map((g) => [g.kind, g.label, g.id, g.count])).toEqual([
      ["group", "A", "A", 5],
      ["group", "B", "B", 3],
      ["rest", "rest", null, 7],
      ["none", "none", null, 5],
    ]);
  });
  it("zooms into the rest on a later page: earlier groups and none stay for the arithmetic but hidden, the rest is what remains", () => {
    const next = [{ _count: 2, design: { name: "C" } }];
    const groups = buildAxis(cols("design"), [top, next], 20, 15);
    expect(groups.map((g) => [g.kind, g.label, g.count, g.hidden])).toEqual([
      ["group", "A", 5, true],
      ["group", "B", 3, true],
      ["group", "C", 2, false],
      ["rest", "rest", 5, false],
      ["none", "none", 5, true],
    ]);
  });

  it("has no rest and no none when the groups overlap", () => {
    const groups = buildAxis(
      cols("countries"),
      [top.map(renameTo("countries"))],
      20,
      null
    );
    expect(groups.map((g) => g.kind)).toEqual(["group", "group"]);
  });
});

const renameTo =
  (field: string) =>
  ({ _count, design }: { _count: number; design: { name: string } }) => ({
    _count,
    [field]: design,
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
  ) => ({ key, label: key, kind, id, count, hidden: false });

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
