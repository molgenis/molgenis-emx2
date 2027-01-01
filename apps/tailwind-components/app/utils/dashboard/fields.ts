import type { IColumn } from "../../../../metadata-utils/src/types";
import type { IDashboardPanel } from "../../../types/dashboard";
import type { IFieldNode } from "./dimensionNodes";
import type { ResolveDimension } from "./filter";
import { defaultLayout, newPanelLayout } from "./layout";
import { newPanel, validOrder } from "./panel";

export type PivotEdge = "rows" | "columns";

export type FieldAction =
  | { to: "chart" }
  | { to: "pivot" }
  | { to: "count" }
  | { to: "replace"; panelId: string }
  | { to: "level"; panelId: string; edge: PivotEdge };

export const MAX_ROW_LEVELS = 3;

export function nextPanelId(panels: IDashboardPanel[]): string {
  const used = panels.map((panel) => Number(panel.id.slice(1)) || 0);
  return `p${Math.max(0, ...used) + 1}`;
}

export const fieldTag = (column: IColumn): string =>
  column.columnType.toLowerCase();

export function applyField(
  panels: IDashboardPanel[],
  node: IFieldNode,
  action: FieldAction,
  resolve: ResolveDimension
): IDashboardPanel[] {
  const dimension = { path: node.dimension.path };
  const key = dimension.path.join("/");
  if (action.to === "count" || action.to === "chart" || action.to === "pivot") {
    const wanted = action.to === "count" ? "table" : "column";
    if (node.kind !== wanted) return panels;
    const made = newPanel(
      nextPanelId(panels),
      action.to,
      [dimension],
      defaultLayout(action.to),
      resolve
    );
    const layout =
      made.kind === "chart"
        ? newPanelLayout("chart", resolve(dimension), made.order)
        : newPanelLayout(action.to, [], "count");
    return [...panels, { ...made, layout }];
  }
  if (node.kind !== "column") return panels;
  const target = panels.find((panel) => panel.id === action.panelId);
  const change = (next: IDashboardPanel) =>
    panels.map((panel) =>
      panel.id === next.id ? validOrder(next, resolve) : panel
    );
  if (action.to === "replace") {
    return target?.kind === "chart"
      ? change({ ...target, dimension, selected: [] })
      : panels;
  }
  if (target?.kind !== "pivot") return panels;
  const held = [...target.rows, ...(target.columns ? [target.columns] : [])];
  if (held.some((entry) => entry.path.join("/") === key)) return panels;
  if (action.edge === "columns") {
    return change({
      ...target,
      columns: dimension,
      selected: { ...target.selected, columns: [] },
    });
  }
  return target.rows.length < MAX_ROW_LEVELS
    ? change({ ...target, rows: [...target.rows, dimension] })
    : panels;
}
