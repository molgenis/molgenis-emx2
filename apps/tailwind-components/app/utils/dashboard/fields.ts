import type { IColumn } from "../../../../metadata-utils/src/types";
import type { IDashboardPanel } from "../../../types/dashboard";
import type { IFieldNode } from "./dimensionNodes";
import type { ResolveDimension } from "./filter";
import { defaultLayout } from "./layout";
import { leafKind } from "./leaf";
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

export function fieldTag(column: IColumn): string {
  switch (leafKind(column)) {
    case "term":
      if (column.columnType === "ONTOLOGY") return "ontology";
      if (column.columnType === "ONTOLOGY_ARRAY") return "ontology_array";
      return "ref";
    case "bool":
      return "boolean";
    case "enum":
      return "enum";
    case "date":
      return "date";
    case "number":
      return "number";
    case "other":
      return "ref";
  }
}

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
    return [
      ...panels,
      newPanel(
        nextPanelId(panels),
        action.to,
        [dimension],
        defaultLayout(action.to),
        resolve
      ),
    ];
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
