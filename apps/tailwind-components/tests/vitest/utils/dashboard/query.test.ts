import { describe, it, expect } from "vitest";
import {
  buildCountQuery,
  buildCubeQuery,
  orderBy,
  buildTotalQuery,
} from "../../../../app/utils/dashboard/query";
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
      "single ontology: top 10 by count, ties by name, plus one row to see whether a next group exists",
      ["status"],
      {},
      "{Collections_cube(filter:{status:{_is_null:false}},orderby:[{_count:DESC},{status:{name:ASC}}],limit:11,offset:0){_count status{name label}}}",
    ],
    [
      "offset pages the next 10",
      ["status"],
      { offset: 10 },
      "{Collections_cube(filter:{status:{_is_null:false}},orderby:[{_count:DESC},{status:{name:ASC}}],limit:11,offset:10){_count status{name label}}}",
    ],
    [
      "nested path through a refback",
      ["subpopulations", "countries"],
      {},
      "{Collections_cube(orderby:[{_count:DESC},{subpopulations:{countries:{name:ASC}}}],limit:12,offset:0){_count subpopulations(filter:{countries:{_is_null:false}}){countries{name label}}}}",
    ],
    [
      "a list node pins the not-null test on the node only, and the page reaches back to offset 0, with room for the null group and one look-ahead row",
      ["subpopulations", "countries"],
      { offset: 20 },
      "{Collections_cube(orderby:[{_count:DESC},{subpopulations:{countries:{name:ASC}}}],limit:32,offset:0){_count subpopulations(filter:{countries:{_is_null:false}}){countries{name label}}}}",
    ],
    [
      "a list leaf with no list node above it keeps the not-null test at the top",
      ["countries"],
      {},
      "{Collections_cube(filter:{countries:{_is_null:false}},orderby:[{_count:DESC},{countries:{name:ASC}}],limit:11,offset:0){_count countries{name label}}}",
    ],
    [
      "every list above the leaf limits its own members",
      ["dataSources", "subpopulations", "countries"],
      {},
      "{Collections_cube(orderby:[{_count:DESC},{dataSources:{subpopulations:{countries:{name:ASC}}}}],limit:12,offset:0){_count dataSources(filter:{subpopulations:{countries:{_is_null:false}}}){subpopulations(filter:{countries:{_is_null:false}}){countries{name label}}}}}",
    ],
    [
      "scalar leaf has no sub-selection",
      ["multipleEntries"],
      {},
      "{Collections_cube(filter:{multipleEntries:{is_null:false}},orderby:[{_count:DESC},{multipleEntries:ASC}],limit:11,offset:0){_count multipleEntries}}",
    ],
    [
      "the panel filter is ANDed with not-none",
      ["status"],
      { filter: { design: { name: { equals: "Longitudinal" } } } },
      '{Collections_cube(filter:{_and:[{design:{name:{equals:"Longitudinal"}}},{status:{_is_null:false}}]},orderby:[{_count:DESC},{status:{name:ASC}}],limit:11,offset:0){_count status{name label}}}',
    ],
    [
      "label order drops the count and sorts the term by label, then name, nulls left out",
      ["status"],
      { order: "label" },
      "{Collections_cube(filter:{status:{_is_null:false}},orderby:[{status:{label:ASC,name:ASC}}],limit:11,offset:0){_count status{name label}}}",
    ],
    [
      "label order pages with the offset",
      ["countries"],
      { order: "label", offset: 10 },
      "{Collections_cube(filter:{countries:{_is_null:false}},orderby:[{countries:{label:ASC,name:ASC}}],limit:11,offset:10){_count countries{name label}}}",
    ],
    [
      "label order below a list node keeps the page from offset 0",
      ["subpopulations", "countries"],
      { order: "label", offset: 10 },
      "{Collections_cube(orderby:[{subpopulations:{countries:{label:ASC,name:ASC}}}],limit:22,offset:0){_count subpopulations(filter:{countries:{_is_null:false}}){countries{name label}}}}",
    ],
    [
      "label order on a scalar sorts the value",
      ["multipleEntries"],
      { order: "label" },
      "{Collections_cube(filter:{multipleEntries:{is_null:false}},orderby:[{multipleEntries:ASC}],limit:11,offset:0){_count multipleEntries}}",
    ],
    [
      "a date gives every year in value order, with no limit",
      ["collectionStartActual"],
      {},
      "{Collections_cube{_count collectionStartActual{name label}}}",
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

describe("buildCountQuery", () => {
  const filter = { status: { name: { equals: "Active" } } };

  it.each([
    [
      "the root, with no cohort filter",
      [],
      undefined,
      "{Collections_cube{_count}}",
    ],
    [
      "the root, with the cohort filter",
      [],
      filter,
      '{Collections_cube(filter:{status:{name:{equals:"Active"}}}){_count}}',
    ],
    [
      "a table reached through one link",
      ["subpopulations"],
      undefined,
      "{Collections_cube{subpopulations{_count}}}",
    ],
    [
      "a table two links away, with the cohort filter",
      ["collectionEvents", "subpopulations"],
      filter,
      '{Collections_cube(filter:{status:{name:{equals:"Active"}}}){collectionEvents{subpopulations{_count}}}}',
    ],
  ])("asks for the count of %s", (_, path, given, expected) => {
    expect(buildCountQuery("Collections", path, given)).toBe(expected);
  });
});

describe("ontology order", () => {
  const ordered = c.withOrder(c.columnsOf.status!);
  const plain = c.columnsOf.status!;

  it("sorts an ontology that carries order by order, then label, then name, with no count and no pie", () => {
    expect(
      buildCubeQuery("Collections", [ordered], { order: "ontology" })
    ).toBe(
      "{Collections_cube(filter:{status:{_is_null:false}},orderby:[{status:{order:ASC,label:ASC,name:ASC}}],limit:11,offset:0){_count status{name label order}}}"
    );
  });

  it("sorts a term without order data by label, as the label order does", () => {
    expect(buildCubeQuery("Collections", [plain], { order: "ontology" })).toBe(
      buildCubeQuery("Collections", [plain], { order: "label" })
    );
  });

  it("keeps the ontology leaf of a nested path in the same shape", () => {
    expect(
      orderBy(
        [c.columnsOf.subpopulations!, c.withOrder(c.columnsOf.countries!)],
        "ontology"
      )
    ).toBe("{subpopulations:{countries:{order:ASC,label:ASC,name:ASC}}}");
  });
});
