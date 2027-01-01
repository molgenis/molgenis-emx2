import type {
  DashboardOrder,
  IDashboardDimension,
  IDashboardLayout,
  IDashboardPanel,
} from "../../../types/dashboard";
import type { IColumn } from "../../../../metadata-utils/src/types";
import { chooseChart } from "./dimension";
import type { ResolveDimension } from "./filter";
import { isLayout, parseLayout } from "./layout";
import type { IGroupByColumn } from "./leaf";

export function panelDimensions(panel: IDashboardPanel): IDashboardDimension[] {
  if (panel.kind === "count") return [];
  return panel.kind === "chart"
    ? [panel.dimension]
    : [...panel.rows, ...(panel.columns ? [panel.columns] : [])];
}

export const isCountView = (panel: IDashboardPanel): boolean =>
  panel.kind !== "count" && panel.view === "count";

export function newPanel(
  id: string,
  kind: IDashboardPanel["kind"],
  dimensions: IDashboardDimension[],
  layout: IDashboardLayout,
  resolve: ResolveDimension
): IDashboardPanel {
  const [first, second] = dimensions;
  if (!first) throw new Error("A panel needs a dimension");
  if (kind === "count") return { id, layout, kind, path: first.path };
  if (kind === "pivot") {
    return newPivot(id, [first], second, layout, resolve);
  }
  return {
    id,
    layout,
    kind,
    dimension: first,
    view: "chart",
    order: defaultOrder(resolve(first)),
    selected: [],
  };
}

export function newPivot(
  id: string,
  rows: IDashboardDimension[],
  columns: IDashboardDimension | undefined,
  layout: IDashboardLayout,
  resolve: ResolveDimension
): IDashboardPanel {
  const [first, ...rest] = rows;
  if (!first) throw new Error("A pivot table needs a row dimension");
  return {
    id,
    layout,
    kind: "pivot",
    rows: [first, ...rest],
    ...(columns ? { columns } : {}),
    order: defaultOrder(resolve(first)),
    selected: { rows: [], columns: [] },
  };
}

type ChartPanel = Extract<IDashboardPanel, { kind: "chart" }>;
type PivotPanel = Extract<IDashboardPanel, { kind: "pivot" }>;

export const asTable = (panel: ChartPanel): PivotPanel => ({
  id: panel.id,
  layout: panel.layout,
  kind: "pivot",
  rows: [panel.dimension],
  order: panel.order,
  selected: { rows: panel.selected, columns: [] },
  ...(panel.hideNone ? { hideNone: true } : {}),
});

export const canBeChart = (panel: PivotPanel): boolean =>
  panel.rows.length === 1 && !panel.columns;

export function asChart(panel: PivotPanel): ChartPanel | null {
  const [dimension] = panel.rows;
  if (!dimension || !canBeChart(panel)) return null;
  return {
    id: panel.id,
    layout: panel.layout,
    kind: "chart",
    dimension,
    view: "chart",
    order: panel.order,
    selected: panel.selected.rows,
    ...(panel.hideNone ? { hideNone: true } : {}),
  };
}

export function withoutLevel(panel: PivotPanel, index: number): PivotPanel {
  const { hideEmpty, columns, ...rest } = panel;
  const rows = panel.rows.filter((_, at) => at !== index);
  if (rows.length === 0 && columns) {
    return {
      ...rest,
      rows: [columns],
      selected: { rows: panel.selected.columns, columns: [] },
      ...(hideEmpty ? { hideEmpty } : {}),
    };
  }
  return {
    ...rest,
    rows,
    ...(columns ? { columns } : {}),
    selected: {
      rows: index === 0 ? [] : panel.selected.rows,
      columns: panel.selected.columns,
    },
    ...(hideEmpty ? { hideEmpty } : {}),
  };
}

export function withoutColumn(panel: PivotPanel): PivotPanel {
  const { columns: _removed, ...rest } = panel;
  return { ...rest, selected: { ...panel.selected, columns: [] } };
}

export const OFFERED_ORDERS: DashboardOrder[] = ["count", "ontology", "label"];

export function orderChoices(
  panel: IDashboardPanel,
  resolve: ResolveDimension
): DashboardOrder[] {
  if (panel.kind === "count") return [];
  const axes = panelDimensions(panel).map(resolve);
  if (axes.every((columns) => chooseChart(columns, "count") === "valueBars")) {
    return [];
  }
  const ontology = axes.some((columns) => hasTermOrder(columns));
  return OFFERED_ORDERS.filter((order) => ontology || order !== "ontology");
}

export function validOrder<P extends IDashboardPanel>(
  panel: P,
  resolve: ResolveDimension
): P {
  if (panel.kind === "count") return panel;
  const choices = orderChoices(panel, resolve);
  const [first] = panelDimensions(panel);
  if (!first || choices.length === 0 || choices.includes(panel.order)) {
    return panel;
  }
  return { ...panel, order: defaultOrder(resolve(first)) };
}

export const defaultOrder = (columns: IColumn[]): DashboardOrder =>
  hasTermOrder(columns) ? "ontology" : "count";

const carriesOrder = (column: IColumn): boolean =>
  "hasOrder" in column && column.hasOrder === true;

const hasTermOrder = (columns: IColumn[]): boolean => {
  const leaf = columns.at(-1);
  return leaf !== undefined && carriesOrder(leaf);
};

type Json = Record<string, unknown>;

const isObject = (value: unknown): value is Json =>
  typeof value === "object" && value !== null && !Array.isArray(value);

const isIds = (value: unknown): value is (string | null)[] =>
  Array.isArray(value) &&
  value.every((id) => id === null || typeof id === "string");

const isDimension = (value: unknown): value is IDashboardDimension =>
  isObject(value) &&
  Array.isArray(value.path) &&
  value.path.length > 0 &&
  value.path.every((id) => typeof id === "string");

const isOptionalFlag = (value: unknown): boolean =>
  value === undefined || typeof value === "boolean";

function isPanel(value: unknown): value is IDashboardPanel {
  if (!isObject(value) || typeof value.id !== "string") return false;
  if (!isLayout(value.layout)) return false;
  if (value.kind === "chart") {
    return (
      isDimension(value.dimension) &&
      (value.view === "chart" || value.view === "count") &&
      isOptionalFlag(value.hideNone) &&
      isIds(value.selected)
    );
  }
  if (value.kind === "count") {
    return (
      Array.isArray(value.path) &&
      value.path.every((id) => typeof id === "string")
    );
  }
  return (
    value.kind === "pivot" &&
    Array.isArray(value.rows) &&
    value.rows.every(isDimension) &&
    (value.columns === undefined || isDimension(value.columns)) &&
    (value.view === undefined || value.view === "count") &&
    isOptionalFlag(value.hideNone) &&
    (value.hideEmpty === undefined || typeof value.hideEmpty === "boolean") &&
    (value.hideSubtotals === undefined ||
      typeof value.hideSubtotals === "boolean") &&
    isObject(value.selected) &&
    isIds(value.selected.rows) &&
    isIds(value.selected.columns)
  );
}

const withTableView = (entry: unknown): unknown =>
  isObject(entry) &&
  entry.kind === "chart" &&
  entry.view === "table" &&
  isDimension(entry.dimension) &&
  isIds(entry.selected)
    ? {
        id: entry.id,
        layout: entry.layout,
        kind: "pivot",
        rows: [entry.dimension],
        order: entry.order,
        selected: { rows: entry.selected, columns: [] },
      }
    : entry;

const withOffered = (entry: unknown): unknown =>
  isObject(entry) &&
  entry.kind !== "count" &&
  !OFFERED_ORDERS.some((order) => order === entry.order)
    ? { ...entry, order: "count" }
    : entry;

const withLayout = (entry: unknown): unknown =>
  isObject(entry) &&
  (entry.kind === "chart" || entry.kind === "pivot" || entry.kind === "count")
    ? { ...entry, layout: parseLayout(entry.layout, entry.kind) }
    : entry;

const withoutDrill = (entry: unknown): unknown => {
  if (!isObject(entry) || !("drill" in entry)) return entry;
  const { drill: _ignored, ...rest } = entry;
  return rest;
};

export function parsePanels(raw: unknown[]): IDashboardPanel[] {
  return raw
    .map(withoutDrill)
    .map(withTableView)
    .map(withOffered)
    .map(withLayout)
    .filter((entry): entry is IDashboardPanel => {
      if (isPanel(entry)) return true;
      console.error("Dropped a dashboard panel that does not parse", entry);
      return false;
    });
}
