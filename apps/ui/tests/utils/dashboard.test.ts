import { afterEach, describe, expect, it, vi } from "vitest";
import type {
  DashboardSavedState,
  DashboardState,
  IDashboardPanel,
  ISavedDashboard,
} from "../../../tailwind-components/types/dashboard";
import {
  dashboardSetting,
  dashboardTableLink,
  decodeState,
  encodeState,
  parseDashboards,
  refuseName,
  sameState,
  visibleDashboards,
} from "../../app/util/dashboard";

const panels: IDashboardPanel[] = [
  {
    id: "p1",
    kind: "chart",
    layout: { height: 4, width: 1 },
    dimension: { path: ["status"] },
    view: "chart",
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

const pageState: DashboardState = {
  root: "Collections",
  panels,
  dashboard: null,
};
const asQuery = (query: ReturnType<typeof encodeState>) =>
  Object.fromEntries(
    Object.entries(query).filter(([, value]) => value !== undefined)
  );

describe("the dashboard state in the URL", () => {
  it("round-trips the root and every panel, including a null selection", () => {
    expect(decodeState(asQuery(encodeState({}, pageState)))).toEqual(pageState);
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

  it("opens a chart stored in table view from an older URL or save as a table of its one dimension", () => {
    const [chart] = panels;
    const older = { ...chart, view: "table", selected: ["Active"] };
    const table = {
      id: chart!.id,
      kind: "pivot",
      rows: [(chart as { dimension: unknown }).dimension],
      order: chart!.kind === "chart" ? chart!.order : "count",
      selected: { rows: ["Active"], columns: [] },
      layout: chart!.layout,
    };
    expect(
      decodeState({ root: "Collections", panels: JSON.stringify([older]) })
        .panels
    ).toEqual([table]);
    const [opened] = parseDashboards([
      {
        key: "dashboard.Old",
        value: JSON.stringify({
          state: { root: "Collections", panels: [older] },
        }),
      },
    ]);
    expect(opened!.state.panels).toEqual([table]);
  });

  it("opens a table without any row level, and a table after Remove of every dimension survives the URL", () => {
    const empty: IDashboardPanel = {
      id: "p9",
      kind: "pivot",
      rows: [],
      order: "count",
      selected: { rows: [], columns: [] },
      layout: { height: 4, width: 2 },
    };
    expect(
      decodeState(
        asQuery(
          encodeState(
            {},
            { root: "Collections", panels: [empty], dashboard: null }
          )
        )
      ).panels
    ).toEqual([empty]);
  });

  it("keeps the size and the order of the panels through the URL", () => {
    const resized: IDashboardPanel[] = [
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
    const opened = { ...pageState, dashboard: "Overview" };
    expect(decodeState(asQuery(encodeState({}, opened)))).toEqual(opened);
  });

  it("leaves the name out when no dashboard is open, and clears an old one", () => {
    expect(
      asQuery(
        encodeState({ dashboard: "Old" }, { ...pageState, dashboard: null })
      )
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
    expect(dashboardTableLink("catalogue-demo", "Subpopulations")).toBe(
      "/catalogue-demo/Subpopulations"
    );
    expect(dashboardTableLink("catalogue-demo", "Persons", "pedigree")).toBe(
      "/pedigree/Persons"
    );
  });
});

const panel: IDashboardPanel = {
  id: "p1",
  kind: "chart",
  layout: { height: 4, width: 1 },
  dimension: { path: ["status"] },
  view: "chart",
  order: "count",
  selected: [],
};

const state: DashboardSavedState = { root: "Collections", panels: [panel] };

const saved = (name: string, role: string | null = null): ISavedDashboard => ({
  name,
  role,
  state,
});

const setting = (name: string, role?: string) => ({
  key: `dashboard.${name}`,
  value: JSON.stringify({ role, state }),
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe("the saved dashboards in the schema settings", () => {
  it("lists the dashboard.* keys by name, with role and state, and skips other keys", () => {
    expect(
      parseDashboards([
        setting("Overview"),
        { key: "menu", value: JSON.stringify({ state }) },
        setting("Sites", "Viewer"),
        setting("Funding", "Manager"),
      ])
    ).toEqual([
      saved("Overview"),
      saved("Sites", "Viewer"),
      saved("Funding", "Manager"),
    ]);
  });

  it("writes the key dashboard.<name> with the role and state as one JSON string, and no role for everyone", () => {
    const everyone = dashboardSetting({ name: "Overview", role: null, state });
    expect(everyone.key).toBe("dashboard.Overview");
    expect(JSON.parse(everyone.value)).toEqual({ state });
    const managers = dashboardSetting({
      name: "Overview",
      role: "Manager",
      state,
    });
    expect(JSON.parse(managers.value)).toEqual({ role: "Manager", state });
  });

  it("opens a panel from an older save in the form the page uses", () => {
    const { order: _, ...older } = panel;
    const [opened] = parseDashboards([
      {
        key: "dashboard.Old",
        value: JSON.stringify({
          state: { root: "Collections", panels: [older] },
        }),
      },
    ]);
    expect(opened!.state.panels).toEqual([panel]);
  });

  it.each([
    ["not JSON", "{oops"],
    ["no state", JSON.stringify({ role: "Viewer" })],
    ["a null value", null],
  ])("skips a dashboard with %s and keeps the others", (_, value) => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    expect(
      parseDashboards([
        { key: "dashboard.Broken", value },
        setting("Fine"),
      ]).map((entry) => entry.name)
    ).toEqual(["Fine"]);
  });
});

describe("who sees which saved dashboard", () => {
  const all = [
    saved("Open"),
    saved("ForViewers", "Viewer"),
    saved("ForManagers", "Manager"),
  ];
  const names = (admin: boolean, roles: string[]) =>
    visibleDashboards(all, admin, roles).map((entry) => entry.name);

  it("shows a dashboard without a role to everyone and one with a role to those who hold it", () => {
    expect(names(false, [])).toEqual(["Open"]);
    expect(names(false, ["Viewer"])).toEqual(["Open", "ForViewers"]);
    expect(names(false, ["Viewer", "Manager"])).toEqual([
      "Open",
      "ForViewers",
      "ForManagers",
    ]);
    expect(names(true, [])).toEqual(["Open", "ForViewers", "ForManagers"]);
  });
});

describe("the name of a dashboard", () => {
  const existing = [saved("Overview"), saved("Sites")];

  it.each([
    ["Overview", "A dashboard named Overview already exists"],
    ["  overview ", "A dashboard named Overview already exists"],
    ["SITES", "A dashboard named Sites already exists"],
    ["", "Enter a name"],
    ["   ", "Enter a name"],
    ["x".repeat(101), "at most 100 characters"],
  ])("refuses %j", (name, message) => {
    expect(refuseName(name, existing, null)).toContain(message);
  });

  it("accepts a new name, also at 1 and 100 characters, and trims it", () => {
    for (const name of ["Funding", " Funding ", "x", "x".repeat(100)]) {
      expect(refuseName(name, existing, null)).toBeNull();
    }
  });

  it("lets a dashboard keep its own name, also in another case, when renamed", () => {
    expect(refuseName("Overview", existing, "Overview")).toBeNull();
    expect(refuseName("OVERVIEW", existing, "Overview")).toBeNull();
    expect(refuseName("Sites", existing, "Overview")).toContain(
      "already exists"
    );
  });
});

describe("whether a state differs from the saved one", () => {
  it("compares the state as the URL holds it", () => {
    expect(sameState(state, { ...state, panels: [{ ...panel }] })).toBe(true);
    expect(
      sameState(state, {
        ...state,
        panels: [{ ...panel, selected: ["Active"] }],
      })
    ).toBe(false);
    expect(sameState(state, { ...state, root: "Networks" })).toBe(false);
    expect(sameState(state, { root: "Collections", panels: [] })).toBe(false);
  });
});
