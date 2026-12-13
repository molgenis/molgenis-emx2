import type { IColumn } from "../../../../metadata-utils/src/types";
import { andFilters, nullFilter } from "./filter";
import { isListColumn } from "./dimension";
import { leafKind, splitLeaf } from "./leaf";

export const CUBE_PAGE_SIZE = 10;

export interface ICubeQueryOptions {
  filter?: Record<string, unknown>;
  offset?: number;
}

function toGraphqlLiteral(value: unknown): string {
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
  const ids = columns.map((column) => column.id);
  const kind = leafKind(leaf.columnType);
  if (kind === "date") {
    return cube(
      rootTableId,
      options.filter,
      "",
      `_count ${select(columns, "{from to}", false)}`
    );
  }
  const named = kind === "term";
  if (!named && kind !== "bool" && kind !== "enum") {
    throw new Error(
      `Column ${leaf.id} of type ${leaf.columnType} cannot be a cube dimension`
    );
  }
  const selection = select(columns, named ? "{name}" : "", true);
  const tiebreak = order(ids, named ? "{name:ASC}" : "ASC");
  const filter = andFilters(options.filter, nullFilter(columns, false));
  const paging = `orderby:[{_count:DESC},${tiebreak}],limit:${CUBE_PAGE_SIZE},offset:${
    options.offset ?? 0
  }`;
  return cube(rootTableId, filter, paging, `_count ${selection}`);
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
  limitMembers: boolean
): string {
  const [head, ...rest] = columns;
  if (!head) return "";
  if (rest.length === 0) return `${head.id}${leafTail}`;
  const members =
    limitMembers && isListColumn(head)
      ? `(filter:${toGraphqlLiteral(nullFilter(rest, false))})`
      : "";
  return `${head.id}${members}{${select(rest, leafTail, limitMembers)}}`;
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
