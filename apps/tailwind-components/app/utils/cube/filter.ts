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
import type { ICubeDimension, ICubePanel } from "../../../types/cube";

export type CubeFilter = Record<string, unknown>;
export interface ICubeParent {
  columns: IColumn[];
  id: string | null;
}
export type ResolveDimension = (dimension: ICubeDimension) => IColumn[];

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

export function parentGroupFilters(parents: ICubeParent[]): CubeFilter[] {
  return parents.map((parent) => groupFilter(parent.columns, parent.id));
}

export function hasListNode(columns: IColumn[]): boolean {
  return columns.slice(0, -1).some(isListColumn);
}

export function parentTopFilters(
  parents: ICubeParent[],
  paths: IColumn[][]
): CubeFilter[] {
  const held = (parent: ICubeParent) =>
    paths.some((columns) =>
      columns.some(
        (column, depth) =>
          depth < columns.length - 1 &&
          isListColumn(column) &&
          parentNodeFilters(columns, depth, [parent]).length > 0
      )
    );
  return parentGroupFilters(parents.filter((parent) => !held(parent)));
}

export function parentNodeFilters(
  columns: IColumn[],
  depth: number,
  parents: ICubeParent[]
): CubeFilter[] {
  const node = columns.slice(0, depth + 1);
  return parents
    .filter((parent) =>
      node.every((column, i) => parent.columns[i]?.id === column.id)
    )
    .map((parent) => groupFilter(parent.columns.slice(node.length), parent.id));
}

export function withValueFilters(
  columns: IColumn[],
  parents: ICubeParent[]
): CubeFilter[] {
  const depth = columns.findIndex(
    (column, at) =>
      at < columns.length - 1 &&
      isListColumn(column) &&
      parentNodeFilters(columns, at, parents).length > 0
  );
  if (depth < 0)
    return [...parentGroupFilters(parents), hasValueFilter(columns)];
  const member = andFilters(
    ...parentNodeFilters(columns, depth, parents),
    hasValueFilter(columns.slice(depth + 1))
  );
  return [
    ...parentTopFilters(parents, [columns]),
    nestedFilter(
      columns.slice(0, depth + 1).map((column) => column.id),
      member ?? {}
    ),
  ];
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
    .map((panel) => selectionFilter(panel, resolve));
  return andFilters(...perPanel);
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
      return { between: yearBounds(leaf, id) };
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

function yearBounds(leaf: IColumn, id: string): [string, string] {
  if (!/^\d{4}$/.test(id)) {
    throw new Error(`Column ${leaf.id}: ${id} is not a year`);
  }
  if (leaf.columnType.startsWith("DATETIME")) {
    return [`${id}-01-01T00:00:00`, `${id}-12-31T23:59:59.999999`];
  }
  return [`${id}-01-01`, `${id}-12-31`];
}

export function rootOf(panel: ICubePanel): string {
  return panel.kind === "chart"
    ? panel.dimension.rootTableId
    : panel.rows.rootTableId;
}

function selectionFilter(
  panel: ICubePanel,
  resolve: ResolveDimension
): CubeFilter | undefined {
  if (panel.kind === "chart") {
    const columns = resolve(panel.dimension);
    const term = panel.drill[panel.drill.length - 1];
    return combine(
      "_or",
      panel.selected.map((id) => groupFilter(columns, id, term))
    );
  }
  const rows = resolve(panel.rows);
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
