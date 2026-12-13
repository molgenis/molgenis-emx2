import type { IColumn } from "../../../../metadata-utils/src/types";
import { andFilters, nullFilter } from "./filter";

export const CUBE_PAGE_SIZE = 10;

export interface ICubeQueryOptions {
  filter?: Record<string, unknown>;
  offset?: number;
}

const NAMED_TYPES = new Set<string>([
  "ONTOLOGY",
  "ONTOLOGY_ARRAY",
  "RADIO",
  "CHECKBOX",
]);
const SCALAR_TYPES = new Set<string>([
  "ENUM",
  "ENUM_ARRAY",
  "BOOL",
  "BOOL_ARRAY",
]);
const DATE_TYPES = new Set<string>([
  "DATE",
  "DATE_ARRAY",
  "DATETIME",
  "DATETIME_ARRAY",
]);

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
  const leaf = columns[columns.length - 1];
  if (!leaf) throw new Error("A cube dimension needs at least one column");
  const ids = columns.map((column) => column.id);
  let selection: string;
  let tiebreak: string;
  if (NAMED_TYPES.has(leaf.columnType)) {
    selection = select(ids, "{name}");
    tiebreak = order(ids, "{name:ASC}");
  } else if (SCALAR_TYPES.has(leaf.columnType)) {
    selection = select(ids, "");
    tiebreak = order(ids, "ASC");
  } else if (DATE_TYPES.has(leaf.columnType)) {
    return cube(
      rootTableId,
      options.filter,
      "",
      `_count ${select(ids, "{from to}")}`
    );
  } else {
    throw new Error(
      `Column ${leaf.id} of type ${leaf.columnType} cannot be a cube dimension`
    );
  }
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

export function buildNoneQuery(
  rootTableId: string,
  columns: IColumn[],
  filter?: Record<string, unknown>
): string {
  return buildTotalQuery(
    rootTableId,
    andFilters(filter, nullFilter(columns, true))
  );
}

function select(ids: string[], leafTail: string): string {
  const [head, ...rest] = ids;
  if (rest.length === 0) return `${head}${leafTail}`;
  return `${head}{${select(rest, leafTail)}}`;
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
