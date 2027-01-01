import { isCountView, panelDimensions } from "./panel";
import type { IColumn } from "../../../../metadata-utils/src/types";
import { isListColumn } from "./dimension";
import {
  keyValues,
  leafKind,
  nestedFilter,
  nullOperator,
  splitLeaf,
  type IGroupByColumn,
} from "./leaf";
import type {
  IDashboardDimension,
  IDashboardPanel,
} from "../../../types/dashboard";

export type GroupByFilter = Record<string, unknown>;
export type ResolveDimension = (dimension: IDashboardDimension) => IColumn[];

export function groupFilter(
  columns: IColumn[],
  id: string | null
): GroupByFilter {
  if (id === null) return noneFilter(columns);
  const { leaf, above } = splitLeaf(columns);
  return nestedFilter([...above, leaf.id], leafFilter(leaf, id));
}

function noneFilter(columns: IColumn[]): GroupByFilter {
  const steps = columns.map((column, depth) =>
    nestedFilter(
      columns.slice(0, depth + 1).map((step) => step.id),
      {
        [depth === columns.length - 1 ? nullOperator(column) : "_is_null"]:
          true,
      }
    )
  );
  const [only] = steps;
  return steps.length === 1 && only ? only : { _or: steps };
}

export function hasValueFilter(columns: IColumn[]): GroupByFilter {
  const { leaf, above } = splitLeaf(columns);
  return nestedFilter([...above, leaf.id], { [nullOperator(leaf)]: false });
}

export function andFilters(
  ...filters: (GroupByFilter | undefined)[]
): GroupByFilter | undefined {
  return combine(
    "_and",
    filters.filter((filter) => filter !== undefined)
  );
}

export function orFilters(filters: GroupByFilter[]): GroupByFilter | undefined {
  return combine("_or", filters);
}

export function hasListNode(columns: IColumn[]): boolean {
  return columns.slice(0, -1).some(isListColumn);
}

export function buildRootFilter(
  panels: IDashboardPanel[],
  forPanelId: string,
  resolve: ResolveDimension
): GroupByFilter | undefined {
  if (!panels.some((panel) => panel.id === forPanelId)) {
    throw new Error(`No panel ${forPanelId}`);
  }
  return andFilters(
    ...panels
      .filter((panel) => panel.id !== forPanelId)
      .map((panel) => selectionFilter(panel, resolve))
  );
}

export const hasHiddenNone = (panel: IDashboardPanel): boolean =>
  panel.kind !== "count" && panel.hideNone === true;

export const noneFilterOf = (
  panel: IDashboardPanel,
  resolve: ResolveDimension
): GroupByFilter | undefined =>
  hasHiddenNone(panel)
    ? andFilters(
        ...panelDimensions(panel).map((dimension) =>
          hasValueFilter(resolve(dimension))
        )
      )
    : undefined;

function leafFilter(leaf: IGroupByColumn, id: string) {
  switch (leafKind(leaf)) {
    case "term":
      return termFilter(leaf, id);
    case "bool":
      return { equals: id === "true" };
    case "enum":
      return { equals: id };
    case "date":
    case "number":
      return { in_bin: [id] };
    case "other":
      throw new Error(
        `Column ${leaf.id} of type ${leaf.columnType} cannot be selected as a group`
      );
  }
}

function termFilter(leaf: IGroupByColumn, id: string) {
  if (!leaf.keyIds) return { name: { equals: id } };
  const values = keyValues(leaf.keyIds, id);
  return Object.fromEntries(
    leaf.keyIds.map((key, i) => [key, { equals: values[i] }])
  );
}

function selectionFilter(
  panel: IDashboardPanel,
  resolve: ResolveDimension
): GroupByFilter | undefined {
  if (panel.kind === "count" || isCountView(panel)) return undefined;
  if (panel.kind === "chart") {
    const columns = resolve(panel.dimension);
    return combine(
      "_or",
      panel.selected.map((id) => groupFilter(columns, id))
    );
  }
  const [first] = panel.rows;
  const rows = first ? resolve(first) : undefined;
  const columnDimension = panel.columns;
  return andFilters(
    rows &&
      combine(
        "_or",
        panel.selected.rows.map((id) => groupFilter(rows, id))
      ),
    columnDimension &&
      combine(
        "_or",
        panel.selected.columns.map((id) =>
          groupFilter(resolve(columnDimension), id)
        )
      )
  );
}

function combine(
  operator: "_or" | "_and",
  filters: GroupByFilter[]
): GroupByFilter | undefined {
  if (filters.length === 0) return undefined;
  const [only] = filters;
  return filters.length === 1 && only ? only : { [operator]: filters };
}
