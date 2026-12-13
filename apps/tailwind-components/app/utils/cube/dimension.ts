import type { IColumn } from "../../../../metadata-utils/src/types";
import type { CubeValue, ICubeRow } from "../../../types/cube";

export type PathKind = "split" | "overlap";
export type ChartKind = "pie" | "bars" | "valueBars";

export interface ICubeGroup {
  key: string;
  label: string;
  count: number | null;
}

const LIST_TYPES = new Set<string>([
  "REF_ARRAY",
  "REFBACK",
  "ONTOLOGY_ARRAY",
  "MULTISELECT",
  "CHECKBOX",
  "ENUM_ARRAY",
  "BOOL_ARRAY",
]);
const DATE_TYPES = new Set<string>([
  "DATE",
  "DATE_ARRAY",
  "DATETIME",
  "DATETIME_ARRAY",
]);
export const NONE_LABEL = "none";

function isRange(
  value: CubeValue | undefined
): value is { from: unknown; to: unknown } {
  return (
    typeof value === "object" &&
    value !== null &&
    "from" in value &&
    "to" in value
  );
}

function isCubeRow(value: CubeValue | undefined): value is ICubeRow {
  return typeof value === "object" && value !== null;
}

export function readDimensionValue(row: ICubeRow, path: string[]): CubeValue {
  let value: CubeValue | undefined = row;
  for (const step of path) {
    if (!isCubeRow(value)) return null;
    value = value[step];
  }
  return value ?? null;
}

export function classifyPath(columns: IColumn[]): PathKind {
  return columns.some((column) => LIST_TYPES.has(column.columnType))
    ? "overlap"
    : "split";
}

export function chooseChart(columns: IColumn[]): ChartKind {
  const leaf = columns[columns.length - 1];
  if (leaf && DATE_TYPES.has(leaf.columnType)) return "valueBars";
  return classifyPath(columns) === "split" ? "pie" : "bars";
}

export function rangeLabel(range: { from: unknown; to: unknown }): string {
  if (typeof range.from === "string") return range.from.slice(0, 4);
  if (range.from == null) return `<${range.to}`;
  if (range.to == null) return `≥${range.from}`;
  return `${range.from}–${range.to}`;
}

export function computeRest(
  kind: PathKind,
  total: number,
  shown: number[],
  none: number
): number | null {
  if (kind === "overlap") return null;
  return total - shown.reduce((sum, count) => sum + count, 0) - none;
}

function groupOf(value: CubeValue): { id: string | null; label: string } {
  if (value === null) return { id: null, label: NONE_LABEL };
  if (typeof value !== "object") {
    return { id: String(value), label: String(value) };
  }
  if (isRange(value)) {
    const label = rangeLabel(value);
    return { id: label, label };
  }
  const name = value.name;
  if (typeof name !== "string") {
    throw new Error("A cube group has no name to use as its label");
  }
  return { id: name, label: name };
}

export function mapGroups(
  rows: ICubeRow[],
  path: string[]
): { groups: ICubeGroup[]; idByKey: Map<string, string | null> } {
  const groups: ICubeGroup[] = [];
  const idByKey = new Map<string, string | null>();
  for (const row of rows) {
    const { id, label } = groupOf(readDimensionValue(row, path));
    let key = label;
    for (let n = 2; idByKey.has(key); n++) key = `${label} (${n})`;
    idByKey.set(key, id);
    groups.push({ key, label: key, count: row._count ?? null });
  }
  return { groups, idByKey };
}
