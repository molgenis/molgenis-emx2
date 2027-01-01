import type { IColumn } from "../../../../metadata-utils/src/types";
import { BOOL_LABELS } from "../filterUtils";
import { isBinned, KEY_PREFIX } from "./leaf";
import type {
  DashboardOrder,
  GroupByValue,
  IGroupByRow,
} from "../../../types/dashboard";

export type PathKind = "split" | "overlap";
export type ChartKind = "pie" | "bars" | "valueBars";

export interface IGroupByGroup {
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
export const NONE_LABEL = "<empty>";

function isGroupByRow(value: GroupByValue | undefined): value is IGroupByRow {
  return typeof value === "object" && value !== null;
}

export function readDimensionValue(
  row: IGroupByRow,
  path: string[]
): GroupByValue {
  let value: GroupByValue | undefined = row;
  for (const step of path) {
    if (!isGroupByRow(value)) return null;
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

export function chooseChart(
  columns: IColumn[],
  order: DashboardOrder
): ChartKind {
  const leaf = columns[columns.length - 1];
  if (leaf && isBinned(leaf)) return "valueBars";
  return order === "count" && classifyPath(columns) === "split"
    ? "pie"
    : "bars";
}

function firstScalar(row: IGroupByRow): GroupByValue | undefined {
  const key = Object.keys(row).find(
    (field) => !field.startsWith("_") && typeof row[field] === "string"
  );
  return key === undefined ? undefined : row[key];
}

function groupOf(value: GroupByValue): { id: string | null; label: string } {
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
    throw new Error("A group has no name or key to use as its label");
  }
  return {
    id: name,
    label:
      numberBinLabel(name) ??
      (typeof value.label === "string" ? value.label : name),
  };
}

const NUMBER_BIN = /^(-?\d+(?:\.\d+)?)?,(-?\d+(?:\.\d+)?)?$/;

function numberBinLabel(name: string): string | null {
  const [, from, to] = NUMBER_BIN.exec(name) ?? [];
  if (from === undefined && to === undefined) return null;
  const show = (end: string) => Number(end).toLocaleString("en-US");
  if (from === undefined) return `under ${show(to!)}`;
  if (to === undefined) return `${show(from)} and over`;
  return `${show(from)} to ${show(to)}`;
}

export function uniqueKey(taken: Set<string>, label: string): string {
  let key = label;
  for (let n = 2; taken.has(key); n++) key = `${label} (${n})`;
  taken.add(key);
  return key;
}

export function groupId(row: IGroupByRow, path: string[]): string | null {
  return groupOf(readDimensionValue(row, path)).id;
}

export function mapGroups(
  rows: IGroupByRow[],
  path: string[]
): IGroupByGroup[] {
  const taken = new Set<string>();
  const groups: IGroupByGroup[] = [];
  for (const row of rows) {
    const { id, label } = groupOf(readDimensionValue(row, path));
    const count = row._count ?? 0;
    const empty = id === null && groups.find((group) => group.id === null);
    if (empty) empty.count += count;
    else groups.push({ key: uniqueKey(taken, label), label, id, count });
  }
  return groups.map((group) => ({ ...group, label: group.key }));
}
