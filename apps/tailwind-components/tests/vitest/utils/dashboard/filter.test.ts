import { describe, it, expect } from "vitest";
import {
  groupFilter,
  buildRootFilter,
  hasHiddenNone,
  noneFilterOf,
} from "../../../../app/utils/dashboard/filter";
import type { IDashboardPanel } from "../../../../types/dashboard";
import * as c from "./fixtures";

const cols = (...path: string[]) => c.resolve(c.dimension(...path));

const chart = (
  id: string,
  path: string[],
  selected: (string | null)[]
): IDashboardPanel => ({
  id,
  kind: "chart",
  layout: { height: 4, width: 1 },
  dimension: { path },
  view: "chart",
  order: "count",
  selected,
});

describe("groupFilter", () => {
  const table: [string, string[], string | null, unknown][] = [
    [
      "single ontology term: equals on its name",
      ["status"],
      "Active",
      { status: { name: { equals: "Active" } } },
    ],
    [
      "ontology term through a refback and an ontology array",
      ["subpopulations", "countries"],
      "Netherlands",
      { subpopulations: { countries: { name: { equals: "Netherlands" } } } },
    ],
    [
      "none on a single ontology",
      ["status"],
      null,
      { status: { _is_null: true } },
    ],
    [
      "none through a ref tests every step of the path, so an empty ref matches too",
      ["organisation", "status"],
      null,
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
      {
        _or: [
          { organisation: { _is_null: true } },
          { organisation: { multipleEntries: { is_null: true } } },
        ],
      },
    ],
    [
      "a DATE year selects its bin by name",
      ["collectionStartActual"],
      "2001-01-01,2002-01-01",
      { collectionStartActual: { in_bin: ["2001-01-01,2002-01-01"] } },
    ],
    [
      "a DATETIME year selects its bin by name",
      ["issued"],
      "2001-01-01T00:00:00,2002-01-01T00:00:00",
      { issued: { in_bin: ["2001-01-01T00:00:00,2002-01-01T00:00:00"] } },
    ],
    [
      "none on a date",
      ["collectionStartActual"],
      null,
      { collectionStartActual: { is_null: true } },
    ],
    [
      "none on a bool uses the scalar operator",
      ["multipleEntries"],
      null,
      { multipleEntries: { is_null: true } },
    ],
    [
      "bool true is a boolean",
      ["multipleEntries"],
      "true",
      { multipleEntries: { equals: true } },
    ],
    [
      "bool false is a boolean",
      ["multipleEntries"],
      "false",
      { multipleEntries: { equals: false } },
    ],
  ];
  it.each(table)("%s", (_name, path, id, expected) => {
    expect(groupFilter(cols(...path), id)).toEqual(expected);
  });
});

describe("groupFilter on a binned number", () => {
  it("filters on the bin by its name", () => {
    expect(groupFilter(cols("participants"), "100,1000")).toEqual({
      participants: { in_bin: ["100,1000"] },
    });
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

  it("lets a panel in count view filter nobody, and still receive the others'", () => {
    const counted = {
      ...chart("a", ["status"], ["Active"]),
      view: "count",
    } as IDashboardPanel;
    const panels = [counted, chart("b", ["design"], ["Longitudinal"])];
    expect(buildRootFilter(panels, "b", resolve)).toBeUndefined();
    expect(buildRootFilter(panels, "a", resolve)).toEqual(longitudinal);
  });

  it("buildRootFilter leaves the value test to noneFilterOf, and keeps the others' selections only", () => {
    const other = chart("b", ["design"], ["Longitudinal"]);
    expect(
      buildRootFilter([chart("a", ["status"], []), other], "a", resolve)
    ).toEqual(longitudinal);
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

describe("hiding <empty> by default", () => {
  const resolve = (dimension: { path: string[] }) => cols(...dimension.path);
  const pivot = {
    id: "p",
    kind: "pivot",
    layout: { height: 4, width: 2 },
    rows: [c.dimension("design"), c.dimension("subpopulations", "countries")],
    columns: c.dimension("countries"),
    order: "count",
    selected: { rows: [], columns: [] },
  } as IDashboardPanel;

  it("asks a panel with hideNone for a value on each of its own dimensions, in chart, table and count view", () => {
    const hiding = (panel: IDashboardPanel) =>
      ({ ...panel, hideNone: true } as IDashboardPanel);
    expect(noneFilterOf(hiding(chart("a", ["status"], [])), resolve)).toEqual({
      status: { _is_null: false },
    });
    expect(
      noneFilterOf(
        hiding({
          ...chart("a", ["status"], []),
          view: "count",
        } as IDashboardPanel),
        resolve
      )
    ).toEqual({ status: { _is_null: false } });
    expect(noneFilterOf(hiding(pivot), resolve)).toEqual({
      _and: [
        { design: { _is_null: false } },
        { subpopulations: { countries: { _is_null: false } } },
        { countries: { _is_null: false } },
      ],
    });
  });

  it("asks nothing of a panel without hideNone, and nothing of a count tile", () => {
    const shown = chart("a", ["status"], []);
    expect(noneFilterOf(shown, resolve)).toBeUndefined();
    expect(hasHiddenNone(shown)).toBe(false);
    const tile = {
      id: "t",
      kind: "count",
      layout: { height: 1, width: 1 },
      path: [],
    } as IDashboardPanel;
    expect(noneFilterOf(tile, resolve)).toBeUndefined();
    expect(hasHiddenNone(tile)).toBe(false);
    expect(hasHiddenNone({ ...pivot, hideNone: true } as IDashboardPanel)).toBe(
      true
    );
  });
});
