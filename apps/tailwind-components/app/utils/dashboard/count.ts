import { groupByRows } from "./axis";
import { readDimensionValue } from "./dimension";
import { leafKind } from "./leaf";
import {
  sortPaths,
  toDimensionPath,
  type IDimensionPath,
} from "./dimensionNodes";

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

export function countTargets(
  paths: IDimensionPath[],
  rootLabel: string
): IDimensionPath[] {
  const trails = new Map<string, IDimensionPath>();
  for (const { columns } of paths) {
    for (let depth = 1; depth < columns.length; depth++) {
      const trail = columns.slice(0, depth);
      const target = toDimensionPath(trail.slice(0, -1), trail[depth - 1]!);
      trails.set(target.value, target);
    }
  }
  const root: IDimensionPath = {
    value: "/",
    label: rootLabel,
    path: [],
    columns: [],
  };
  return [root, ...sortPaths([...trails.values()])];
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
  return link?.refTableId && leafKind(link.columnType) === "other"
    ? { tableId: link.refTableId, schemaId: link.refSchemaId }
    : null;
}
