import type { LocationQuery, LocationQueryRaw } from "vue-router";
import type { DashboardState, IDashboardPanel } from "../../../types/dashboard";
import { parsePanels } from "./panel";

export function encodeState(
  query: LocationQuery,
  { root, panels, dashboard }: DashboardState
): LocationQueryRaw {
  return {
    ...query,
    root: root ?? undefined,
    dashboard: dashboard ?? undefined,
    panels: panels.length === 0 ? undefined : JSON.stringify(panels),
  };
}

export function decodeState(query: LocationQuery): DashboardState {
  const root =
    typeof query.root === "string" && query.root !== "" ? query.root : null;
  const dashboard =
    typeof query.dashboard === "string" && query.dashboard !== ""
      ? query.dashboard
      : null;
  return {
    root,
    panels: root === null ? [] : decodePanels(query.panels),
    dashboard,
  };
}

function decodePanels(raw: unknown): IDashboardPanel[] {
  if (typeof raw !== "string") return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsePanels(parsed) : [];
  } catch (error) {
    console.error("The panels in the URL are not valid JSON", error);
    return [];
  }
}
