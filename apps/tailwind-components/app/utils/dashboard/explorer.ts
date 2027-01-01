import {
  andFilters,
  type GroupByFilter,
  type ResolveDimension,
} from "./filter";
import type { IColumn } from "../../../../metadata-utils/src/types";
import { parseFiltersFromUrl } from "../filterUrlParams";
import type { IDashboardPanel } from "../../../types/dashboard";

export type ExplorerLink =
  | { kind: "all" }
  | {
      kind: "filtered";
      params: Record<string, string>;
      withChildren: GroupByFilter;
    }
  | { kind: "inexpressible" };

const SEPARATOR = "|";

export function explorerLink(
  panels: IDashboardPanel[],
  resolve: ResolveDimension
): ExplorerLink {
  const params: Record<string, string> = {};
  const filters: GroupByFilter[] = [];
  for (const panel of panels) {
    if (panel.kind === "count") continue;
    if (panel.kind === "pivot") {
      const { rows, columns } = panel.selected;
      if (rows.length + columns.length > 0) return { kind: "inexpressible" };
      continue;
    }
    const selected = panel.selected;
    if (selected.length === 0) continue;
    const columns = resolve(panel.dimension);
    const [column] = columns;
    const names = selected.filter((id) => id !== null);
    if (
      columns.length !== 1 ||
      column === undefined ||
      !["ONTOLOGY", "ONTOLOGY_ARRAY"].includes(column.columnType) ||
      names.length !== selected.length ||
      !survivesParser(column, names) ||
      column.id in params
    ) {
      return { kind: "inexpressible" };
    }
    params[column.id] = names.join(SEPARATOR);
    filters.push({ [column.id]: { _match_any_including_children: names } });
  }
  const withChildren = andFilters(...filters);
  return withChildren
    ? { kind: "filtered", params, withChildren }
    : { kind: "all" };
}

function survivesParser(column: IColumn, names: string[]): boolean {
  const { filters } = parseFiltersFromUrl(
    { [column.id]: names.join(SEPARATOR) },
    [column]
  );
  return (
    JSON.stringify(filters.get(column.id)?.value) === JSON.stringify(names)
  );
}

export const dashboardTableLink = (
  schema: string,
  tableId: string,
  schemaId?: string
): string => `/${schemaId ?? schema}/${tableId}`;
