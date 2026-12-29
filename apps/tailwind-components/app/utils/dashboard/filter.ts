import type { IColumn } from "../../../../metadata-utils/src/types";
import { isListColumn } from "./dimension";
import {
  keyValues,
  leafKind,
  nestedFilter,
  nullOperator,
  splitLeaf,
  type ICubeColumn,
} from "./leaf";
import type {
  IDashboardDimension,
  IDashboardPanel,
} from "../../../types/dashboard";

export type CubeFilter = Record<string, unknown>;
export type ResolveDimension = (dimension: IDashboardDimension) => IColumn[];

export function groupFilter(
  columns: IColumn[],
  id: string | null,
  drillTerm?: string
): CubeFilter {
  if (id === null) return noneFilter(columns);
  const { leaf, above } = splitLeaf(columns);
  return nestedFilter([...above, leaf.id], leafFilter(leaf, id, drillTerm));
}

function noneFilter(columns: IColumn[]): CubeFilter {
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

export function hasValueFilter(columns: IColumn[]): CubeFilter {
  const { leaf, above } = splitLeaf(columns);
  return nestedFilter([...above, leaf.id], { [nullOperator(leaf)]: false });
}

export function andFilters(
  ...filters: (CubeFilter | undefined)[]
): CubeFilter | undefined {
  return combine(
    "_and",
    filters.filter((filter) => filter !== undefined)
  );
}

export function orFilters(filters: CubeFilter[]): CubeFilter | undefined {
  return combine("_or", filters);
}

export function hasListNode(columns: IColumn[]): boolean {
  return columns.slice(0, -1).some(isListColumn);
}

export function buildRootFilter(
  panels: IDashboardPanel[],
  forPanelId: string,
  resolve: ResolveDimension
): CubeFilter | undefined {
  if (!panels.some((panel) => panel.id === forPanelId)) {
    throw new Error(`No panel ${forPanelId}`);
  }
  return andFilters(
    ...panels
      .filter((panel) => panel.id !== forPanelId)
      .map((panel) => selectionFilter(panel, resolve))
  );
}

function leafFilter(leaf: ICubeColumn, id: string, drillTerm?: string) {
  switch (leafKind(leaf.columnType)) {
    case "term": {
      const classifiedFurther = drillTerm !== undefined && id !== drillTerm;
      return classifiedFurther
        ? { _match_any_including_children: [id] }
        : termFilter(leaf, id);
    }
    case "bool":
      return { equals: id === "true" };
    case "enum":
      return { equals: id };
    case "date":
      return { in_bin: [id] };
    case "other":
      throw new Error(
        `Column ${leaf.id} of type ${leaf.columnType} cannot be selected as a cube group`
      );
  }
}

function termFilter(leaf: ICubeColumn, id: string) {
  if (!leaf.keyIds) return { name: { equals: id } };
  const values = keyValues(leaf.keyIds, id);
  return Object.fromEntries(
    leaf.keyIds.map((key, i) => [key, { equals: values[i] }])
  );
}

function selectionFilter(
  panel: IDashboardPanel,
  resolve: ResolveDimension
): CubeFilter | undefined {
  if (panel.kind === "count") return undefined;
  if (panel.kind === "chart") {
    const columns = resolve(panel.dimension);
    const term = panel.drill[panel.drill.length - 1];
    return combine(
      "_or",
      panel.selected.map((id) => groupFilter(columns, id, term))
    );
  }
  const rows = resolve(panel.rows[0]);
  const columnDimension = panel.columns;
  return andFilters(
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
  filters: CubeFilter[]
): CubeFilter | undefined {
  if (filters.length === 0) return undefined;
  const [only] = filters;
  return filters.length === 1 && only ? only : { [operator]: filters };
}
