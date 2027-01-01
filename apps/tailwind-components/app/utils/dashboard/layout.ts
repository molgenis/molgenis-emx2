import type { IColumn } from "../../../../metadata-utils/src/types";
import { chooseChart } from "./dimension";
import type {
  DashboardOrder,
  IDashboardLayout,
  IDashboardPanel,
} from "../../../types/dashboard";

const DEFAULT_LAYOUT: Record<IDashboardPanel["kind"], IDashboardLayout> = {
  chart: { height: 4, width: 1 },
  pivot: { height: 4, width: 2 },
  count: { height: 1, width: 1 },
};

export const defaultLayout = (
  kind: IDashboardPanel["kind"]
): IDashboardLayout => ({
  ...DEFAULT_LAYOUT[kind],
});

const PIE: IDashboardLayout = { height: 3, width: 1 };
const BARS: IDashboardLayout = { height: 3, width: 2 };
const TABLE: IDashboardLayout = { height: 2, width: 2 };

export const newPanelLayout = (
  kind: IDashboardPanel["kind"],
  columns: IColumn[],
  order: DashboardOrder
): IDashboardLayout => {
  if (kind === "pivot") return { ...TABLE };
  if (kind === "count") return defaultLayout("count");
  return { ...(chooseChart(columns, order) === "pie" ? PIE : BARS) };
};

export const isLayout = (value: unknown): value is IDashboardLayout =>
  typeof value === "object" &&
  value !== null &&
  "height" in value &&
  (value.height === 1 ||
    value.height === 2 ||
    value.height === 3 ||
    value.height === 4) &&
  "width" in value &&
  (value.width === 1 || value.width === 2 || value.width === 3);

export const parseLayout = (
  value: unknown,
  kind: IDashboardPanel["kind"]
): IDashboardLayout =>
  isLayout(value)
    ? { height: value.height, width: value.width }
    : defaultLayout(kind);

export function movePanel<T extends { id: string }>(
  panels: T[],
  id: string,
  toIndex: number
): T[] {
  const moved = panels.find((panel) => panel.id === id);
  if (!moved || toIndex < 0 || toIndex >= panels.length) return panels;
  const rest = panels.filter((panel) => panel.id !== id);
  return [...rest.slice(0, toIndex), moved, ...rest.slice(toIndex)];
}
