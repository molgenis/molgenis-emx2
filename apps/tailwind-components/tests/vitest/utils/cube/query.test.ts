import { describe, it, expect } from "vitest";
import {
  buildWithValueQuery,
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
      "{Collections_cube(filter:{subpopulations:{countries:{_is_null:false}}},orderby:[{_count:DESC},{subpopulations:{countries:{name:ASC}}}],limit:10,offset:0){_count subpopulations(filter:{countries:{_is_null:false}}){countries{name}}}}",
    ],
    [
      "every list above the leaf limits its own members",
      ["dataSources", "subpopulations", "countries"],
      {},
      "{Collections_cube(filter:{dataSources:{subpopulations:{countries:{_is_null:false}}}},orderby:[{_count:DESC},{dataSources:{subpopulations:{countries:{name:ASC}}}}],limit:10,offset:0){_count dataSources(filter:{subpopulations:{countries:{_is_null:false}}}){subpopulations(filter:{countries:{_is_null:false}}){countries{name}}}}}",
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
