import type { IColumn } from "../../../../metadata-utils/src/types";
import {
  andFilters,
  nullFilter,
  hasListNode,
  parentTopFilters,
  parentNodeFilters,
  type ICubeParent,
} from "./filter";
import { isListColumn, readDimensionValue } from "./dimension";
import type { ICubeRow } from "../../../types/cube";
import { leafKind, splitLeaf } from "./leaf";

export const CUBE_PAGE_SIZE = 10;

export interface ICubeQueryOptions {
  filter?: Record<string, unknown>;
  offset?: number;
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
  const parents = options.parents ?? [];
  const parentFilters = parentTopFilters(parents, [columns]);
  const ids = columns.map((column) => column.id);
  const kind = leafKind(leaf.columnType);
  if (kind === "date") {
    return cube(
      rootTableId,
      andFilters(options.filter, ...parentFilters),
      "",
      `_count ${select(columns, "{from to}", false, parents)}`
    );
  }
  const named = kind === "term";
  if (!named && kind !== "bool" && kind !== "enum") {
    throw new Error(
      `Column ${leaf.id} of type ${leaf.columnType} cannot be a cube dimension`
    );
  }
  const selection = select(columns, named ? "{name}" : "", true, parents);
  const tiebreak = order(ids, named ? "{name:ASC}" : "ASC");
  const filter = andFilters(
    options.filter,
    ...parentFilters,
    hasListNode(columns) ? undefined : nullFilter(columns, false)
  );
  const offset = options.offset ?? 0;
  const paging = hasListNode(columns)
    ? `orderby:[{_count:DESC},${tiebreak}],limit:${
        offset + CUBE_PAGE_SIZE + 1
      },offset:0`
    : `orderby:[{_count:DESC},${tiebreak}],limit:${CUBE_PAGE_SIZE},offset:${offset}`;
  return cube(rootTableId, filter, paging, `_count ${selection}`);
}

export function pageGroupRows(
  rows: ICubeRow[],
  columns: IColumn[],
  offset: number
): ICubeRow[] {
  if (!hasListNode(columns)) return rows;
  const path = columns.map((column) => column.id);
  return rows
    .filter((row) => readDimensionValue(row, path) !== null)
    .slice(offset, offset + CUBE_PAGE_SIZE);
}

export function buildTotalQuery(
  rootTableId: string,
  filter?: Record<string, unknown>
): string {
  return cube(rootTableId, filter, "", "_count");
}

export function buildWithValueQuery(
  rootTableId: string,
  columns: IColumn[],
  filter?: Record<string, unknown>
): string {
  return buildTotalQuery(
    rootTableId,
    andFilters(filter, nullFilter(columns, false))
  );
}

function select(
  columns: IColumn[],
  leafTail: string,
  limitMembers: boolean,
  parents: ICubeParent[],
  depth = 0
): string {
  const head = columns[depth];
  if (!head) return "";
  if (depth === columns.length - 1) return `${head.id}${leafTail}`;
  const memberFilter = isListColumn(head)
    ? andFilters(
        limitMembers ? nullFilter(columns.slice(depth + 1), false) : undefined,
        ...parentNodeFilters(columns, depth, parents)
      )
    : undefined;
  const members = memberFilter
    ? `(filter:${toGraphqlLiteral(memberFilter)})`
    : "";
  return `${head.id}${members}{${select(
    columns,
    leafTail,
    limitMembers,
    parents,
    depth + 1
  )}}`;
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
