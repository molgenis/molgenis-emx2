import { groupByRows } from "./axis";
import { readDimensionValue } from "./dimension";
import { leafKind } from "../../utils/leaf";
import type { IDimensionPath } from "../../utils/dimensionNodes";

export interface ICountTable {
  tableId: string;
  schemaId?: string;
}

export function readCount(
  response: unknown,
  root: string,
  path: string[]
): number {
  const row = groupByRows(response, root)[0];
  const node = row ? readDimensionValue(row, path) : null;
  return typeof node === "object" && node !== null ? node._count ?? 0 : 0;
}

export function countTable(
  paths: IDimensionPath[] | null,
  path: string[],
  root: string | null
): ICountTable | null {
  if (paths === null || root === null) return null;
  if (path.length === 0) return { tableId: root };
  const through = paths.find(
    (entry) =>
      entry.path.length >= path.length &&
      path.every((id, depth) => entry.path[depth] === id)
  );
  const link = through?.columns[path.length - 1];
  return link?.refTableId && leafKind(link) === "other"
    ? { tableId: link.refTableId, schemaId: link.refSchemaId }
    : null;
}
