import { describe, it, expect } from "vitest";
import {
  groupFilter,
  buildRootFilter,
} from "../../../../app/utils/dashboard/filter";
import type { IDashboardPanel } from "../../../../types/dashboard";
import * as c from "./fixtures";

const cols = (...path: string[]) => c.resolve(c.dimension(...path));

const chart = (
  id: string,
  path: string[],
  selected: (string | null)[],
  drill: string[] = []
): IDashboardPanel => ({
  id,
  kind: "chart",
  layout: { height: 4, width: 1 },
  dimension: { path },
  view: "chart",
  drill,
  order: "count",
  selected,
});

describe("groupFilter", () => {
  const table: [
    string,
    string[],
    string | null,
    string | undefined,
    unknown
  ][] = [
    [
      "single ontology term: equals on its name",
      ["status"],
      "Active",
      undefined,
      { status: { name: { equals: "Active" } } },
    ],
    [
      "ontology term through a refback and an ontology array",
      ["subpopulations", "countries"],
      "Netherlands",
      undefined,
      { subpopulations: { countries: { name: { equals: "Netherlands" } } } },
    ],
    [
      "none on a single ontology",
      ["status"],
      null,
      undefined,
      { status: { _is_null: true } },
    ],
    [
      "none through a ref tests every step of the path, so an empty ref matches too",
      ["organisation", "status"],
      null,
      undefined,
      {
        _or: [
          { organisation: { _is_null: true } },
          { organisation: { status: { _is_null: true } } },
        ],
      },
    ],
    [
      "none through a ref to a scalar leaf uses the scalar operator at the leaf and _is_null above it",
      ["organisation", "multipleEntries"],
      null,
      undefined,
      {
        _or: [
          { organisation: { _is_null: true } },
          { organisation: { multipleEntries: { is_null: true } } },
        ],
      },
    ],
    [
      "a drilled child includes its descendants",
      ["populationAgeGroups"],
      "Adult",
      "Adult population",
      { populationAgeGroups: { _match_any_including_children: ["Adult"] } },
    ],
    [
      "the drilled term itself is not classified further: equals",
      ["populationAgeGroups"],
      "Adult population",
      "Adult population",
      { populationAgeGroups: { name: { equals: "Adult population" } } },
    ],
    [
      "drilled term below a list goes in the same path",
      ["subpopulations", "ageGroups"],
      "Adult",
      "Adult population",
      {
        subpopulations: {
          ageGroups: { _match_any_including_children: ["Adult"] },
        },
      },
    ],
    [
      "a DATE year selects its bin by name",
      ["collectionStartActual"],
      "2001-01-01,2002-01-01",
      undefined,
      { collectionStartActual: { in_bin: ["2001-01-01,2002-01-01"] } },
    ],
    [
      "a DATETIME year selects its bin by name",
      ["issued"],
      "2001-01-01T00:00:00,2002-01-01T00:00:00",
      undefined,
      { issued: { in_bin: ["2001-01-01T00:00:00,2002-01-01T00:00:00"] } },
    ],
    [
      "none on a date",
      ["collectionStartActual"],
      null,
      undefined,
      { collectionStartActual: { is_null: true } },
    ],
    [
      "none on a bool uses the scalar operator",
      ["multipleEntries"],
      null,
      undefined,
      { multipleEntries: { is_null: true } },
    ],
    [
      "bool true is a boolean",
      ["multipleEntries"],
      "true",
      undefined,
      { multipleEntries: { equals: true } },
    ],
    [
      "bool false is a boolean",
      ["multipleEntries"],
      "false",
      undefined,
      { multipleEntries: { equals: false } },
    ],
  ];
  it.each(table)("%s", (_name, path, id, drillTerm, expected) => {
    expect(groupFilter(cols(...path), id, drillTerm)).toEqual(expected);
  });
});

describe("groupFilter refusals", () => {
  it("throws for a non-date range leaf", () => {
    expect(() =>
      groupFilter([{ id: "age", label: "age", columnType: "INT" }], "18–65")
    ).toThrow(/age/);
  });
});

describe("buildRootFilter", () => {
  const resolve = c.resolve;
  const active = { status: { name: { equals: "Active" } } };
  const closed = { status: { name: { equals: "Closed" } } };
  const longitudinal = { design: { name: { equals: "Longitudinal" } } };

  it("is undefined when no other panel selects anything", () => {
    const panels = [
      chart("a", ["status"], []),
      chart("b", ["design"], ["Longitudinal"]),
    ];
    expect(buildRootFilter(panels, "b", resolve)).toBeUndefined();
  });

  it("takes one other panel's single selection as is", () => {
    const panels = [
      chart("a", ["status"], ["Active"]),
      chart("b", ["design"], []),
    ];
    expect(buildRootFilter(panels, "b", resolve)).toEqual(active);
  });

  it("ORs within a panel and ANDs across panels", () => {
    const panels = [
      chart("a", ["status"], ["Active", "Closed"]),
      chart("b", ["design"], ["Longitudinal"]),
      chart("c", ["countries"], []),
    ];
    expect(buildRootFilter(panels, "c", resolve)).toEqual({
      _and: [{ _or: [active, closed] }, longitudinal],
    });
  });

  it("lets a count tile make no selection and still receive the others'", () => {
    const tile: IDashboardPanel = {
      id: "t",
      kind: "count",
      layout: { height: 2, width: 1 },
      path: ["subpopulations"],
    };
    const panels = [chart("a", ["status"], ["Active"]), tile];
    expect(buildRootFilter(panels, "t", resolve)).toEqual(active);
    expect(buildRootFilter(panels, "a", resolve)).toBeUndefined();
  });

  it("leaves out the panel's own selection", () => {
    const panels = [
      chart("a", ["status"], ["Active"]),
      chart("b", ["design"], ["Longitudinal"]),
    ];
    expect(buildRootFilter(panels, "a", resolve)).toEqual(longitudinal);
  });

  it("keeps one entry per panel when two panels select on the same list", () => {
    const panels = [
      chart("a", ["subpopulations", "countries"], ["Netherlands"]),
      chart("b", ["subpopulations", "countries"], ["Germany"]),
      chart("c", ["status"], []),
    ];
    expect(buildRootFilter(panels, "c", resolve)).toEqual({
      _and: [
        { subpopulations: { countries: { name: { equals: "Netherlands" } } } },
        { subpopulations: { countries: { name: { equals: "Germany" } } } },
      ],
    });
  });

  it("uses the panel's drill term for not classified further", () => {
    const panels = [
      chart(
        "a",
        ["populationAgeGroups"],
        ["Adult population", "Adult"],
        ["Adult population"]
      ),
      chart("b", ["status"], []),
    ];
    expect(buildRootFilter(panels, "b", resolve)).toEqual({
      _or: [
        { populationAgeGroups: { name: { equals: "Adult population" } } },
        { populationAgeGroups: { _match_any_including_children: ["Adult"] } },
      ],
    });
  });

  it("ORs a pivot's rows, ORs its columns, and ANDs the two axes", () => {
    const pivot: IDashboardPanel = {
      id: "p",
      kind: "pivot",
      layout: { height: 4, width: 2 },
      rows: [c.dimension("design")],
      columns: c.dimension("countries"),
      order: "count",
      selected: {
        rows: ["Longitudinal", "Cross-sectional"],
        columns: ["Netherlands", null],
      },
    };
    expect(
      buildRootFilter([pivot, chart("b", ["status"], [])], "b", resolve)
    ).toEqual({
      _and: [
        {
          _or: [
            longitudinal,
            { design: { name: { equals: "Cross-sectional" } } },
          ],
        },
        {
          _or: [
            { countries: { name: { equals: "Netherlands" } } },
            { countries: { _is_null: true } },
          ],
        },
      ],
    });
  });

  it("ignores column selections when the pivot has no column dimension", () => {
    const pivot: IDashboardPanel = {
      id: "p",
      kind: "pivot",
      layout: { height: 4, width: 2 },
      rows: [c.dimension("design")],
      order: "count",
      selected: { rows: ["Longitudinal"], columns: ["Netherlands"] },
    };
    expect(
      buildRootFilter([pivot, chart("b", ["status"], [])], "b", resolve)
    ).toEqual(longitudinal);
  });

  it("filters a pivot with only one axis selected on that axis alone", () => {
    const pivot: IDashboardPanel = {
      id: "p",
      kind: "pivot",
      layout: { height: 4, width: 2 },
      rows: [c.dimension("design")],
      order: "count",
      selected: { rows: ["Longitudinal"], columns: [] },
    };
    expect(
      buildRootFilter([pivot, chart("b", ["status"], [])], "b", resolve)
    ).toEqual(longitudinal);
  });
});
