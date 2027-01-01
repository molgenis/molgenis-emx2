import { afterEach, describe, expect, it, vi } from "vitest";
import type {
  DashboardSavedState,
  IDashboardPanel,
  ISavedDashboard,
} from "../../../tailwind-components/types/dashboard";
import {
  dashboardSetting,
  parseDashboards,
  refuseName,
  sameState,
  visibleDashboards,
} from "../../app/util/dashboard";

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
