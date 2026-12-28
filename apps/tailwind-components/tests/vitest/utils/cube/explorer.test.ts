import { describe, it, expect } from "vitest";
import { explorerLink } from "../../../../app/utils/cube/explorer";
import type { ICubePanel } from "../../../../types/cube";
import * as c from "./fixtures";

const chart = (
  id: string,
  path: string[],
  selected: (string | null)[],
  drill: string[] = []
): ICubePanel => ({
  id,
  kind: "chart",
  layout: { height: "full", width: 1 },
  dimension: { path },
  view: "chart",
  drill,
  order: "count",
  selected,
});

const pivot = (selected: string[]): ICubePanel => ({
  id: "pv",
  kind: "pivot",
  layout: { height: "full", width: 1 },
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
            layout: { height: "half", width: 1 },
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
    ["a drilled chart", [chart("a", ["design"], ["X"], ["X"])]],
    ["a date bin", [chart("a", ["collectionStartActual"], ["2001"])]],
    [
      "a column below a reverse link",
      [chart("a", ["subpopulations", "countries"], ["X"])],
    ],
    ["a pivot selection", [pivot(["X"])]],
    ["a value with the | separator", [chart("a", ["design"], ["a|b"])]],
  ] as [string, ICubePanel[]][])("is not expressible for %s", (_, panels) => {
    expect(explorerLink(panels, c.resolve)).toEqual({ kind: "inexpressible" });
  });
});
