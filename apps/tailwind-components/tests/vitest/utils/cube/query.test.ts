import { describe, it, expect } from "vitest";
import {
  buildNoneQuery,
  buildCubeQuery,
  buildTotalQuery,
  toGraphqlLiteral,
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
      "{Collections_cube(filter:{subpopulations:{countries:{_is_null:false}}},orderby:[{_count:DESC},{subpopulations:{countries:{name:ASC}}}],limit:10,offset:0){_count subpopulations{countries{name}}}}",
    ],
    [
      "scalar leaf has no sub-selection",
      ["alive"],
      {},
      "{Collections_cube(filter:{alive:{_is_null:false}},orderby:[{_count:DESC},{alive:ASC}],limit:10,offset:0){_count alive}}",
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
    expect(() => build(["dataResources"])).toThrow(/dataResources/);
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

describe("toGraphqlLiteral", () => {
  const table: [string, unknown, string][] = [
    ["string is quoted and escaped", 'a"b', '"a\\"b"'],
    ["boolean", true, "true"],
    ["number", 3, "3"],
    ["array", ["a", { b: null }], '["a",{b:null}]'],
  ];
  it.each(table)("%s", (_name, value, expected) => {
    expect(toGraphqlLiteral(value)).toBe(expected);
  });
});

describe("buildNoneQuery", () => {
  const none = (path: string[], filter?: Record<string, unknown>) =>
    buildNoneQuery("Collections", c.resolve(c.dimension(...path)), filter);

  it("counts the roots with no value", () => {
    expect(none(["status"])).toBe(
      "{Collections_cube(filter:{status:{_is_null:true}}){_count}}"
    );
  });

  it("ANDs the panel filter with the null test, through a list", () => {
    expect(
      none(["subpopulations", "countries"], {
        design: { name: { equals: "Longitudinal" } },
      })
    ).toBe(
      '{Collections_cube(filter:{_and:[{design:{name:{equals:"Longitudinal"}}},{subpopulations:{countries:{_is_null:true}}}]}){_count}}'
    );
  });
});
