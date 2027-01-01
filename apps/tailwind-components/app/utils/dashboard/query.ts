import type { IColumn } from "../../../../metadata-utils/src/types";
import type { DashboardOrder } from "../../../types/dashboard";
import {
  andFilters,
  hasValueFilter,
  hasListNode,
  type GroupByFilter,
} from "./filter";
import { isListColumn } from "./dimension";
import { leafKind, leafTail, splitLeaf, termOrder } from "./leaf";

export const GROUP_BY_PAGE_SIZE = 10;

export interface IGroupByQueryOptions {
  filter?: GroupByFilter;
  offset?: number;
  order?: DashboardOrder;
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

export function buildGroupByQuery(
  rootTableId: string,
  columns: IColumn[],
  options: IGroupByQueryOptions = {}
): string {
  const { leaf } = splitLeaf(columns);
  const tail = leafTail(leaf, options.order);
  const years = leafKind(leaf.columnType) === "date";
  const selection = newSelection();
  addPath(selection, columns, tail, (depth) => [
    years ? undefined : hasValueFilter(columns.slice(depth + 1)),
  ]);
  const body = `_count ${renderSelection(selection)}`;
  if (years) return groupBy(rootTableId, options.filter, "", body);
  const listed = hasListNode(columns);
  const filter = andFilters(
    options.filter,
    listed ? undefined : hasValueFilter(columns)
  );
  const offset = options.offset ?? 0;
  const window = listed
    ? `limit:${offset + GROUP_BY_PAGE_SIZE + 2},offset:0`
    : `limit:${GROUP_BY_PAGE_SIZE + 1},offset:${offset}`;
  return groupBy(
    rootTableId,
    filter,
    `orderby:[${orderBy(columns, options.order)}],${window}`,
    body
  );
}

export function orderBy(columns: IColumn[], order: DashboardOrder = "count") {
  const { leaf } = splitLeaf(columns);
  const byValue = nested(
    columns.map((column) => column.id),
    leafTail(leaf) ? termOrder(leaf, order) : "ASC"
  );
  return order === "count" ? `{_count:DESC},${byValue}` : byValue;
}

export const buildTotalQuery = (
  rootTableId: string,
  filter?: Record<string, unknown>
): string => buildCountQuery(rootTableId, [], filter);

export function buildCountQuery(
  rootTableId: string,
  path: string[],
  filter?: Record<string, unknown>
): string {
  const node = path.reduceRight((inner, id) => `${id}{${inner}}`, "_count");
  return groupBy(rootTableId, filter, "", node);
}

interface ISelectionNode {
  children: Map<string, ISelectionNode>;
  filters: Map<string, GroupByFilter>;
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
  tail: string | null,
  listFilters: (depth: number) => (GroupByFilter | undefined)[]
) {
  let node = top;
  for (const [depth, column] of columns.entries()) {
    const known = node.children.get(column.id);
    if (tail === null && !known) return;
    const child = known ?? newSelection();
    node.children.set(column.id, child);
    if (depth === columns.length - 1) {
      if (tail !== null) child.tail = tail;
      return;
    }
    if (isListColumn(column)) {
      for (const filter of listFilters(depth)) {
        if (filter) child.filters.set(JSON.stringify(filter), filter);
      }
    }
    node = child;
  }
}

export function renderSelection(node: ISelectionNode): string {
  return [...node.children]
    .map(([id, child]) => {
      if (child.tail !== null) return `${id}${child.tail}`;
      const filter = andFilters(...child.filters.values());
      const args = filter ? `(filter:${toGraphqlLiteral(filter)})` : "";
      return `${id}${args}{${renderSelection(child)}}`;
    })
    .join(" ");
}

function nested(ids: string[], leafOrder: string): string {
  const [head, ...rest] = ids;
  return `{${head}:${rest.length === 0 ? leafOrder : nested(rest, leafOrder)}}`;
}

function groupBy(
  rootTableId: string,
  filter: Record<string, unknown> | undefined,
  paging: string,
  selection: string
): string {
  const args = [filter ? `filter:${toGraphqlLiteral(filter)}` : "", paging]
    .filter(Boolean)
    .join(",");
  return `{${rootTableId}_groupBy${args ? `(${args})` : ""}{${selection}}}`;
}
