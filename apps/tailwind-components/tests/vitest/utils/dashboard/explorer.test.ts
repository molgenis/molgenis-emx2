import { describe, it, expect } from "vitest";
import { explorerLink } from "../../../../app/utils/dashboard/explorer";
import type { IDashboardPanel } from "../../../../types/dashboard";
import { parseFiltersFromUrl } from "../../../../app/utils/filterUrlParams";
import * as c from "./fixtures";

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

const pivot = (selected: string[]): IDashboardPanel => ({
  id: "pv",
  kind: "pivot",
  layout: { height: 4, width: 1 },
  rows: [c.dimension("design")],
  columns: c.dimension("countries"),
  order: "count",
  selected: { rows: selected, columns: [] },
});

describe("explorerLink", () => {
  it("is all rows when nothing is selected, a count tile included", () => {
    expect(
      explorerLink(
        [
          chart("a", ["design"], []),
          {
            id: "t",
            kind: "count",
            path: [],
            layout: { height: 2, width: 1 },
          },
        ],
        c.resolve
      )
    ).toEqual({ kind: "all" });
  });

  it("writes one column param per panel, values joined with |, and the same selection counted with children", () => {
    const link = explorerLink(
      [
        chart("a", ["design"], ["Longitudinal"]),
        chart("b", ["countries"], ["Netherlands", "Belgium"]),
      ],
      c.resolve
    );
    expect(link).toEqual({
      kind: "filtered",
      params: { design: "Longitudinal", countries: "Netherlands|Belgium" },
      withChildren: {
        _and: [
          { design: { _match_any_including_children: ["Longitudinal"] } },
          {
            countries: {
              _match_any_including_children: ["Netherlands", "Belgium"],
            },
          },
        ],
      },
    });
  });

  it.each([
    [
      "the same column in two panels",
      [chart("a", ["design"], ["X"]), chart("b", ["design"], ["Y"])],
    ],
    ["a none group", [chart("a", ["design"], [null])]],
    ["a date bin", [chart("a", ["collectionStartActual"], ["2001"])]],
    [
      "a column below a reverse link",
      [chart("a", ["subpopulations", "countries"], ["X"])],
    ],
    ["a pivot selection", [pivot(["X"])]],
    ["a value with the | separator", [chart("a", ["design"], ["a|b"])]],
  ] as [string, IDashboardPanel[]][])(
    "is not expressible for %s",
    (_, panels) => {
      expect(explorerLink(panels, c.resolve)).toEqual({
        kind: "inexpressible",
      });
    }
  );
});

describe("explorerLink against the explorer's own URL parser", () => {
  const read = (names: string[]) => {
    const link = explorerLink([chart("a", ["countries"], names)], c.resolve);
    if (link.kind !== "filtered") return link;
    const { filters } = parseFiltersFromUrl(link.params, [
      c.columnsOf.countries!,
    ]);
    return JSON.stringify(filters.get("countries")?.value);
  };

  it.each([
    [
      "names with spaces, brackets and hyphens",
      ["Aged (65-79 years)", "Infants and toddlers (2-23 months)"],
    ],
    ["names with a comma or a slash", ["Congo, Republic", "a/b"]],
  ])("reads back exactly the selected names for %s", (_, names) => {
    const read_ = read(names);
    expect(typeof read_).toBe("string");
    for (const name of names)
      expect(read_).toContain(JSON.stringify(name).slice(1, -1));
  });

  it.each([
    ["a plus sign, which the parser turns into a space", "Aged (80+ years)"],
    ["the word the parser reads as an is-null test", "null"],
    ["the word the parser reads as a not-null test", "!null"],
  ])("is not expressible for a name with %s", (_, name) => {
    expect(read([name])).toEqual({ kind: "inexpressible" });
  });
});

describe("explorerLink with a panel in count view", () => {
  it("ignores the selection of a chart or table shown as a count", () => {
    const chartCount = {
      ...chart("a", ["design"], ["Longitudinal"]),
      view: "count",
    } as IDashboardPanel;
    const tableCount = {
      ...pivot(["Longitudinal"]),
      view: "count",
    } as IDashboardPanel;
    expect(explorerLink([chartCount, tableCount], c.resolve)).toEqual({
      kind: "all",
    });
  });
});
