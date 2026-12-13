import { describe, it, expect } from "vitest";
import type { ICubeRow } from "../../../../types/cube";
import {
  buildWithValueQuery,
  pageGroupRows,
  buildCubeQuery,
  buildTotalQuery,
} from "../../../../app/utils/cube/query";
import * as c from "./fixtures";

const build = (
  path: string[],
  options: Parameters<typeof buildCubeQuery>[2] = {}
) => buildCubeQuery("Collections", c.resolve(c.dimension(...path)), options);

describe("buildCubeQuery", () => {
  const table: [
    string,
    string[],
    Parameters<typeof buildCubeQuery>[2],
    string
  ][] = [
    [
      "single ontology: top 10 by count, ties by name",
      ["status"],
      {},
      "{Collections_cube(filter:{status:{_is_null:false}},orderby:[{_count:DESC},{status:{name:ASC}}],limit:10,offset:0){_count status{name}}}",
    ],
    [
      "offset pages the next 10",
      ["status"],
      { offset: 10 },
      "{Collections_cube(filter:{status:{_is_null:false}},orderby:[{_count:DESC},{status:{name:ASC}}],limit:10,offset:10){_count status{name}}}",
    ],
    [
      "nested path through a refback",
      ["subpopulations", "countries"],
      {},
      "{Collections_cube(orderby:[{_count:DESC},{subpopulations:{countries:{name:ASC}}}],limit:11,offset:0){_count subpopulations(filter:{countries:{_is_null:false}}){countries{name}}}}",
    ],
    [
      "a list node pins the not-null test on the node only, and the page reaches back to offset 0 to leave the null group out",
      ["subpopulations", "countries"],
      { offset: 20 },
      "{Collections_cube(orderby:[{_count:DESC},{subpopulations:{countries:{name:ASC}}}],limit:31,offset:0){_count subpopulations(filter:{countries:{_is_null:false}}){countries{name}}}}",
    ],
    [
      "a list leaf with no list node above it keeps the not-null test at the top",
      ["countries"],
      {},
      "{Collections_cube(filter:{countries:{_is_null:false}},orderby:[{_count:DESC},{countries:{name:ASC}}],limit:10,offset:0){_count countries{name}}}",
    ],
    [
      "every list above the leaf limits its own members",
      ["dataSources", "subpopulations", "countries"],
      {},
      "{Collections_cube(orderby:[{_count:DESC},{dataSources:{subpopulations:{countries:{name:ASC}}}}],limit:11,offset:0){_count dataSources(filter:{subpopulations:{countries:{_is_null:false}}}){subpopulations(filter:{countries:{_is_null:false}}){countries{name}}}}}",
    ],
    [
      "scalar leaf has no sub-selection",
      ["multipleEntries"],
      {},
      "{Collections_cube(filter:{multipleEntries:{is_null:false}},orderby:[{_count:DESC},{multipleEntries:ASC}],limit:10,offset:0){_count multipleEntries}}",
    ],
    [
      "the panel filter is ANDed with not-none",
      ["status"],
      { filter: { design: { name: { equals: "Longitudinal" } } } },
      '{Collections_cube(filter:{_and:[{design:{name:{equals:"Longitudinal"}}},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}],limit:10,offset:0){_count status{name}}}',
    ],
    [
      "a date gives every year in value order, with no limit",
      ["collectionStartActual"],
      {},
      "{Collections_cube{_count collectionStartActual{from to}}}",
    ],
  ];
  it.each(table)("%s", (_name, path, options, expected) => {
    expect(build(path, options)).toBe(expected);
  });

  it("refuses a column that is not a dimension", () => {
    expect(() => build(["dataSources"])).toThrow(/dataSources/);
  });
});

describe("buildTotalQuery", () => {
  it("counts the roots with no dimension", () => {
    expect(buildTotalQuery("Collections")).toBe("{Collections_cube{_count}}");
  });

  it("applies the filter", () => {
    expect(
      buildTotalQuery("Collections", {
        status: { name: { equals: "Active" } },
      })
    ).toBe(
      '{Collections_cube(filter:{status:{name:{equals:"Active"}}}){_count}}'
    );
  });
});

describe("buildWithValueQuery", () => {
  const withValue = (path: string[], filter?: Record<string, unknown>) =>
    buildWithValueQuery("Collections", c.resolve(c.dimension(...path)), filter);

  it("counts the roots with a value on the path", () => {
    expect(withValue(["status"])).toBe(
      "{Collections_cube(filter:{status:{_is_null:false}}){_count}}"
    );
  });

  it("ANDs the panel filter, with the scalar operator for a scalar leaf below a list", () => {
    expect(
      withValue(["collectionEvents", "startDate"], {
        design: { name: { equals: "Longitudinal" } },
      })
    ).toBe(
      '{Collections_cube(filter:{_and:[{design:{name:{equals:"Longitudinal"}}},{collectionEvents:{startDate:{is_null:false}}}]}){_count}}'
    );
  });
});

describe("pageGroupRows", () => {
  const row = (name: string | null, count: number): ICubeRow => ({
    _count: count,
    subpopulations: name === null ? null : { countries: { name } },
  });
  const columns = c.resolve(c.dimension("subpopulations", "countries"));

  it("drops the null group and keeps the groups of the page", () => {
    const rows = [
      row("A", 9),
      row(null, 8),
      ...[7, 6, 5].map((n) => row(`B${n}`, n)),
    ];
    const found = pageGroupRows(rows, columns, 0);
    expect(found.map((r) => r._count)).toEqual([9, 7, 6, 5]);
  });

  it("slices the page out of the groups before it", () => {
    const rows = Array.from({ length: 25 }, (_, i) => row(`G${i}`, 100 - i));
    rows.splice(3, 0, row(null, 50));
    const found = pageGroupRows(rows, columns, 10);
    expect(found.map((r) => r._count)).toEqual(
      Array.from({ length: 10 }, (_, i) => 100 - 10 - i)
    );
  });

  it("leaves rows alone when no list node pins the path", () => {
    const rows = [
      { _count: 3, status: { name: "A" } },
      { _count: 2, status: null },
    ];
    expect(pageGroupRows(rows, c.resolve(c.dimension("status")), 0)).toEqual(
      rows
    );
  });
});
