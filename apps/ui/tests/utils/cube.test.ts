import { describe, expect, it, vi } from "vitest";
import type {
  CubePageState,
  ICubePanel,
} from "../../../tailwind-components/types/cube";
import { cubeTableLink, decodeState, encodeState } from "../../app/util/cube";

const panels: ICubePanel[] = [
  {
    id: "p1",
    kind: "chart",
    layout: { height: 4, width: 1 },
    dimension: { path: ["status"] },
    view: "chart",
    drill: [],
    order: "label",
    selected: ["Active", null],
  },
  {
    id: "p2",
    kind: "pivot",
    layout: { height: 4, width: 2 },
    rows: [{ path: ["design"] }],
    columns: { path: ["countries"] },
    order: "count",
    selected: { rows: [], columns: ["Netherlands"] },
  },
  {
    id: "p3",
    kind: "count",
    layout: { height: 2, width: 1 },
    path: ["subpopulations"],
  },
  {
    id: "p4",
    kind: "count",
    layout: { height: 2, width: 2 },
    path: [],
  },
];

const state: CubePageState = {
  root: "Collections",
  panels,
  dashboard: null,
};
const asQuery = (query: ReturnType<typeof encodeState>) =>
  Object.fromEntries(
    Object.entries(query).filter(([, value]) => value !== undefined)
  );

describe("the cube page state in the URL", () => {
  it("round-trips the root and every panel, including a null selection", () => {
    expect(decodeState(asQuery(encodeState({}, state)))).toEqual(state);
  });

  it("keeps the other query keys, and drops panels when none is left", () => {
    const written = encodeState(
      { other: "x", panels: "[]", root: "Old" },
      { root: "Networks", panels: [], dashboard: null }
    );
    expect(asQuery(written)).toEqual({ other: "x", root: "Networks" });
  });

  it("clears root and panels when the state has neither", () => {
    expect(
      asQuery(
        encodeState(
          { root: "Old", panels: "[]" },
          { root: null, panels: [], dashboard: null }
        )
      )
    ).toEqual({});
  });

  it("opens a panel from an older URL, which has no order, in count order", () => {
    const { order: _, ...older } = panels[0]!;
    expect(
      decodeState({ root: "Collections", panels: JSON.stringify([older]) })
    ).toEqual({
      root: "Collections",
      panels: [{ ...panels[0], order: "count" }],
      dashboard: null,
    });
  });

  it("keeps the size and the order of the panels through the URL", () => {
    const resized: ICubePanel[] = [
      { ...panels[1]!, layout: { height: 2, width: 3 } },
      { ...panels[0]!, layout: { height: 2, width: 1 } },
    ];
    expect(
      decodeState(
        asQuery(
          encodeState(
            {},
            { root: "Collections", panels: resized, dashboard: null }
          )
        )
      ).panels
    ).toEqual(resized);
  });

  it("gives a panel from an older URL, without a layout, the default of its kind", () => {
    const [chart, pivot] = panels.map(({ layout: _, ...older }) => older);
    expect(
      decodeState({
        root: "Collections",
        panels: JSON.stringify([chart, { ...pivot, layout: { width: 9 } }]),
      }).panels.map((panel) => panel.layout)
    ).toEqual([
      { height: 4, width: 1 },
      { height: 4, width: 2 },
    ]);
  });

  it("opens empty without a root, also when the panels are there, as in an old URL", () => {
    const old = JSON.stringify(
      panels.map((panel) =>
        panel.kind === "chart"
          ? {
              ...panel,
              dimension: { rootTableId: "Collections", path: ["status"] },
            }
          : panel
      )
    );
    expect(decodeState({ panels: old })).toEqual({
      root: null,
      panels: [],
      dashboard: null,
    });
    expect(decodeState({})).toEqual({
      root: null,
      panels: [],
      dashboard: null,
    });
  });

  it("drops a panel that does not parse and keeps the page", () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    expect(
      decodeState({ root: "C", panels: JSON.stringify([{}, ...panels]) })
    ).toEqual({ root: "C", panels, dashboard: null });
  });

  it.each([undefined, "", "{not json", '{"id":"p1"}', ["a", "b"], "[1]"])(
    "opens with no panels for panels %j",
    (raw) => {
      vi.spyOn(console, "error").mockImplementation(() => {});
      expect(decodeState({ root: "C", panels: raw })).toEqual({
        root: "C",
        panels: [],
        dashboard: null,
      });
    }
  );

  it.each([undefined, "", ["a", "b"], null])(
    "opens with no root for %j",
    (raw) => {
      expect(decodeState({ root: raw })).toEqual({
        root: null,
        panels: [],
        dashboard: null,
      });
    }
  );
});

describe("the opened dashboard in the URL", () => {
  it("round-trips the name beside the root and the panels", () => {
    const opened = { ...state, dashboard: "Overview" };
    expect(decodeState(asQuery(encodeState({}, opened)))).toEqual(opened);
  });

  it("leaves the name out when no dashboard is open, and clears an old one", () => {
    expect(
      asQuery(encodeState({ dashboard: "Old" }, { ...state, dashboard: null }))
    ).not.toHaveProperty("dashboard");
  });

  it("keeps the name when the URL holds no panels", () => {
    expect(decodeState({ root: "Collections", dashboard: "Overview" })).toEqual(
      { root: "Collections", panels: [], dashboard: "Overview" }
    );
    expect(decodeState({ dashboard: "Overview" }).dashboard).toBe("Overview");
  });

  it.each([undefined, "", ["a", "b"], null])("ignores the name %j", (raw) => {
    expect(decodeState({ root: "C", dashboard: raw }).dashboard).toBeNull();
  });
});

describe("the link of a count tile", () => {
  it("opens the table in the page's schema, or in the schema the link column points to", () => {
    expect(cubeTableLink("catalogue-demo", "Subpopulations")).toBe(
      "/catalogue-demo/Subpopulations"
    );
    expect(cubeTableLink("catalogue-demo", "Persons", "pedigree")).toBe(
      "/pedigree/Persons"
    );
  });
});
