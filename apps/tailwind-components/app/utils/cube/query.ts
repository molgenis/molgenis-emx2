import type { IColumn } from "../../../../metadata-utils/src/types";
import type { CubeOrder } from "../../../types/cube";
import {
  andFilters,
  hasValueFilter,
  hasListNode,
  parentTopFilters,
  parentNodeFilters,
  type CubeFilter,
  type ICubeParent,
} from "./filter";
import { isListColumn } from "./dimension";
import { leafKind, leafTail, splitLeaf, termOrder } from "./leaf";

export const CUBE_PAGE_SIZE = 10;

export interface ICubeQueryOptions {
  filter?: CubeFilter;
  offset?: number;
  order?: CubeOrder;
  parents?: ICubeParent[];
}

export function toGraphqlLiteral(value: unknown): string {
  if (Array.isArray(value)) return `[${value.map(toGraphqlLiteral).join(",")}]`;
  if (value !== null && typeof value === "object") {
    const fields = Object.entries(value).map(
      ([key, entry]) => `${key}:${toGraphqlLiteral(entry)}`
    );
    return `{${fields.join(",")}}`;
  }
  return JSON.stringify(value);
}

export function buildCubeQuery(
  rootTableId: string,
  columns: IColumn[],
  options: ICubeQueryOptions = {}
): string {
  const { leaf } = splitLeaf(columns);
  const tail = leafTail(leaf);
  const years = leafKind(leaf.columnType) === "date";
  const parents = options.parents ?? [];
  const selection = newSelection();
  addPath(selection, columns, tail, (depth) => [
    years ? undefined : hasValueFilter(columns.slice(depth + 1)),
    ...parentNodeFilters(columns, depth, parents),
  ]);
  const body = `_count ${renderSelection(selection, false)}`;
  const parentFilters = parentTopFilters(parents, [columns]);
  if (years) {
    return cube(
      rootTableId,
      andFilters(options.filter, ...parentFilters),
      "",
      body
    );
  }
  const listed = hasListNode(columns);
  const filter = andFilters(
    options.filter,
    ...parentFilters,
    listed ? undefined : hasValueFilter(columns)
  );
  const offset = options.offset ?? 0;
  const byLabel = options.order === "label";
  const byValue = order(
    columns.map((column) => column.id),
    tail ? termOrder(leaf, byLabel) : "ASC"
  );
  const sort = byLabel ? byValue : `{_count:DESC},${byValue}`;
  const window = listed
    ? `limit:${offset + CUBE_PAGE_SIZE + 2},offset:0`
    : `limit:${CUBE_PAGE_SIZE + 1},offset:${offset}`;
  return cube(rootTableId, filter, `orderby:[${sort}],${window}`, body);
}

export function buildTotalQuery(
  rootTableId: string,
  filter?: Record<string, unknown>
): string {
  return cube(rootTableId, filter, "", "_count");
}

interface ISelectionNode {
  children: Map<string, ISelectionNode>;
  filters: Map<string, CubeFilter>;
  tail: string | null;
}

export const newSelection = (): ISelectionNode => ({
  children: new Map(),
  filters: new Map(),
  tail: null,
});

export function addPath(
  top: ISelectionNode,
  columns: IColumn[],
  tail: string,
  listFilters: (depth: number) => (CubeFilter | undefined)[]
) {
  let node = top;
  columns.forEach((column, depth) => {
    const child = node.children.get(column.id) ?? newSelection();
    node.children.set(column.id, child);
    if (depth === columns.length - 1) {
      child.tail = tail;
      return;
    }
    if (isListColumn(column)) {
      for (const filter of listFilters(depth)) {
        if (filter) child.filters.set(JSON.stringify(filter), filter);
      }
    }
    node = child;
  });
}

export function renderSelection(
  node: ISelectionNode,
  counted: boolean
): string {
  return [...node.children]
    .map(([id, child]) => {
      if (child.tail !== null) return `${id}${child.tail}`;
      const filter = andFilters(...child.filters.values());
      const args = filter ? `(filter:${toGraphqlLiteral(filter)})` : "";
      const inner = renderSelection(child, counted);
      return `${id}${args}{${counted ? "_count " : ""}${inner}}`;
    })
    .join(" ");
}

function order(ids: string[], leafOrder: string): string {
  const [head, ...rest] = ids;
  return `{${head}:${rest.length === 0 ? leafOrder : order(rest, leafOrder)}}`;
}

function cube(
  rootTableId: string,
  filter: Record<string, unknown> | undefined,
  paging: string,
  selection: string
): string {
  const args = [filter ? `filter:${toGraphqlLiteral(filter)}` : "", paging]
    .filter(Boolean)
    .join(",");
  return `{${rootTableId}_cube${args ? `(${args})` : ""}{${selection}}}`;
}
