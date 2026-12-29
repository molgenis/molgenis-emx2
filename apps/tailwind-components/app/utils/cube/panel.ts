import type {
  CubeOrder,
  ICubeDimension,
  ICubeLayout,
  ICubePanel,
} from "../../../types/cube";
import type { IColumn } from "../../../../metadata-utils/src/types";
import { chooseChart } from "./dimension";
import type { ResolveDimension } from "./filter";
import { isLayout, parseLayout } from "./layout";
import type { ICubeColumn } from "./leaf";

export function panelDimensions(panel: ICubePanel): ICubeDimension[] {
  if (panel.kind === "count") return [];
  return panel.kind === "chart"
    ? [panel.dimension]
    : [...panel.rows, ...(panel.columns ? [panel.columns] : [])];
}

export function newPanel(
  id: string,
  kind: ICubePanel["kind"],
  dimensions: ICubeDimension[],
  layout: ICubeLayout,
  resolve: ResolveDimension
): ICubePanel {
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
    drill: [],
    order: defaultOrder(resolve(first)),
    selected: [],
  };
}

export function newPivot(
  id: string,
  rows: ICubeDimension[],
  columns: ICubeDimension | undefined,
  layout: ICubeLayout,
  resolve: ResolveDimension
): ICubePanel {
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

export const OFFERED_ORDERS: CubeOrder[] = ["count", "ontology", "label"];

export const ORDER_LABELS: Record<CubeOrder, string> = {
  count: "Count",
  ontology: "Ontology",
  label: "Label",
};

export function orderChoices(
  panel: ICubePanel,
  resolve: ResolveDimension
): CubeOrder[] {
  if (panel.kind === "count") return [];
  const axes = panelDimensions(panel).map(resolve);
  if (axes.every((columns) => chooseChart(columns, "count") === "valueBars")) {
    return [];
  }
  const ontology = axes.some((columns) => hasTermOrder(columns));
  return OFFERED_ORDERS.filter((order) => ontology || order !== "ontology");
}

export function validOrder<P extends ICubePanel>(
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

export const defaultOrder = (columns: IColumn[]): CubeOrder =>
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

const isDimension = (value: unknown): value is ICubeDimension =>
  isObject(value) &&
  Array.isArray(value.path) &&
  value.path.length > 0 &&
  value.path.every((id) => typeof id === "string");

function isPanel(value: unknown): value is ICubePanel {
  if (!isObject(value) || typeof value.id !== "string") return false;
  if (!isLayout(value.layout)) return false;
  if (value.kind === "chart") {
    return (
      isDimension(value.dimension) &&
      (value.view === "chart" || value.view === "table") &&
      Array.isArray(value.drill) &&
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
    value.rows.length > 0 &&
    value.rows.every(isDimension) &&
    (value.columns === undefined || isDimension(value.columns)) &&
    (value.hideEmpty === undefined || typeof value.hideEmpty === "boolean") &&
    isObject(value.selected) &&
    isIds(value.selected.rows) &&
    isIds(value.selected.columns)
  );
}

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

export function parsePanels(raw: unknown[]): ICubePanel[] {
  return raw
    .map(withOffered)
    .map(withLayout)
    .filter((entry): entry is ICubePanel => {
      if (isPanel(entry)) return true;
      console.error("Dropped a cube panel that does not parse", entry);
      return false;
    });
}
