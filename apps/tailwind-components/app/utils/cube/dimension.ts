import type { IColumn } from "../../../../metadata-utils/src/types";
import { BOOL_LABELS } from "../filterUtils";
import { KEY_PREFIX, leafKind } from "./leaf";
import type { CubeOrder, CubeValue, ICubeRow } from "../../../types/cube";

export type PathKind = "split" | "overlap";
export type ChartKind = "pie" | "bars" | "valueBars";

export interface ICubeGroup {
  key: string;
  label: string;
  id: string | null;
  count: number;
}

const LIST_TYPES = new Set<string>([
  "REF_ARRAY",
  "REFBACK",
  "ONTOLOGY_ARRAY",
  "MULTISELECT",
  "CHECKBOX",
  "ENUM_ARRAY",
  "BOOL_ARRAY",
  "DATE_ARRAY",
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

export function isListColumn(column: IColumn): boolean {
  return LIST_TYPES.has(column.columnType);
}

export function classifyPath(columns: IColumn[]): PathKind {
  return columns.some(isListColumn) ? "overlap" : "split";
}

export function chooseChart(columns: IColumn[], order: CubeOrder): ChartKind {
  const leaf = columns[columns.length - 1];
  if (leaf && leafKind(leaf.columnType) === "date") return "valueBars";
  return order === "count" && classifyPath(columns) === "split"
    ? "pie"
    : "bars";
}

export function rangeLabel(range: { from: unknown; to: unknown }): string {
  if (typeof range.from === "string") return range.from.slice(0, 4);
  if (range.from == null) return `<${range.to}`;
  if (range.to == null) return `≥${range.from}`;
  return `${range.from}–${range.to}`;
}

function firstScalar(row: ICubeRow): CubeValue | undefined {
  const key = Object.keys(row).find(
    (field) => !field.startsWith("_") && typeof row[field] === "string"
  );
  return key === undefined ? undefined : row[key];
}

function groupOf(value: CubeValue): { id: string | null; label: string } {
  if (value === null) return { id: null, label: NONE_LABEL };
  if (typeof value === "boolean") {
    return {
      id: String(value),
      label: BOOL_LABELS[String(value)] ?? String(value),
    };
  }
  if (typeof value !== "object") {
    return { id: String(value), label: String(value) };
  }
  if (isRange(value)) {
    const label = rangeLabel(value);
    return { id: label, label };
  }
  const named = value.label ?? value.name;
  const keys = Object.keys(value)
    .filter((field) => field.startsWith(KEY_PREFIX))
    .map((field) => value[field]);
  if (keys.length > 0) {
    const id = keys.length === 1 ? String(keys[0]) : JSON.stringify(keys);
    return {
      id,
      label: typeof named === "string" ? named : keys.join(" "),
    };
  }
  const name = value.name ?? firstScalar(value);
  if (typeof name !== "string") {
    throw new Error("A cube group has no name or key to use as its label");
  }
  return {
    id: name,
    label: typeof value.label === "string" ? value.label : name,
  };
}

export function uniqueKey(taken: Set<string>, label: string): string {
  let key = label;
  for (let n = 2; taken.has(key); n++) key = `${label} (${n})`;
  taken.add(key);
  return key;
}

export function groupId(row: ICubeRow, path: string[]): string | null {
  return groupOf(readDimensionValue(row, path)).id;
}

export function mapGroups(rows: ICubeRow[], path: string[]): ICubeGroup[] {
  const taken = new Set<string>();
  return rows.map((row) => {
    const { id, label } = groupOf(readDimensionValue(row, path));
    const key = uniqueKey(taken, label);
    return { key, label: key, id, count: row._count ?? 0 };
  });
}
