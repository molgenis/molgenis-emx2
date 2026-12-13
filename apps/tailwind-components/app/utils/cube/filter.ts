import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubeDimension, ICubePanel } from "../../../types/cube";

export type CubeFilter = Record<string, unknown>;
export type ResolveDimension = (dimension: ICubeDimension) => IColumn[];

const NAMED_TYPES = new Set<string>([
  "ONTOLOGY",
  "ONTOLOGY_ARRAY",
  "RADIO",
  "CHECKBOX",
]);
const BOOL_TYPES = new Set<string>(["BOOL", "BOOL_ARRAY"]);
const ENUM_TYPES = new Set<string>(["ENUM", "ENUM_ARRAY"]);

export function groupFilter(
  columns: IColumn[],
  id: string | null,
  drillTerm?: string
): CubeFilter {
  const leaf = columns[columns.length - 1];
  if (!leaf) throw new Error("A cube dimension needs at least one column");
  const above = columns.slice(0, -1).map((column) => column.id);
  return wrap(above, { [leaf.id]: leafFilter(leaf, id, drillTerm) });
}

export function buildRootFilter(
  panels: ICubePanel[],
  forPanelId: string,
  resolve: ResolveDimension
): CubeFilter | undefined {
  const own = panels.find((panel) => panel.id === forPanelId);
  if (!own) throw new Error(`No panel ${forPanelId}`);
  const root = rootOf(own);
  const perPanel = panels
    .filter((panel) => panel.id !== forPanelId && rootOf(panel) === root)
    .map((panel) => combine("_or", selectionFilters(panel, resolve)))
    .filter((filter) => filter !== undefined);
  return combine("_and", perPanel);
}

function leafFilter(leaf: IColumn, id: string | null, drillTerm?: string) {
  if (id === null) return { _is_null: true };
  if (NAMED_TYPES.has(leaf.columnType)) {
    const classifiedFurther = drillTerm !== undefined && id !== drillTerm;
    return classifiedFurther
      ? { _match_any_including_children: [id] }
      : { name: { equals: id } };
  }
  if (BOOL_TYPES.has(leaf.columnType)) return { equals: id === "true" };
  if (ENUM_TYPES.has(leaf.columnType)) return { equals: id };
  throw new Error(
    `Column ${leaf.id} of type ${leaf.columnType} cannot be selected as a cube group`
  );
}

function wrap(path: string[], inner: CubeFilter): CubeFilter {
  return path.reduceRight<CubeFilter>((acc, id) => ({ [id]: acc }), inner);
}

function rootOf(panel: ICubePanel): string {
  return panel.kind === "chart"
    ? panel.dimension.rootTableId
    : panel.rows.rootTableId;
}

function selectionFilters(
  panel: ICubePanel,
  resolve: ResolveDimension
): CubeFilter[] {
  if (panel.kind === "chart") {
    const columns = resolve(panel.dimension);
    return panel.selected.map((id) =>
      groupFilter(columns, id, panel.drill[panel.drill.length - 1])
    );
  }
  const rows = resolve(panel.rows);
  const columns = panel.columns ? resolve(panel.columns) : [];
  return [
    ...panel.selected.rows.map((id) => groupFilter(rows, id)),
    ...panel.selected.columns.map((id) => groupFilter(columns, id)),
  ];
}

function combine(
  operator: "_or" | "_and",
  filters: CubeFilter[]
): CubeFilter | undefined {
  if (filters.length === 0) return undefined;
  const [only] = filters;
  return filters.length === 1 && only ? only : { [operator]: filters };
}
