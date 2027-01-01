import type { ColumnType, IColumn } from "../../../../metadata-utils/src/types";
import type { DashboardOrder } from "../../../types/dashboard";
import { setNestedValue } from "../buildGqlFilter";

export type IGroupByColumn = IColumn & {
  keyIds?: string[];
  hasName?: boolean;
  hasOrder?: boolean;
};
export const KEY_PREFIX = "_key_";

export type LeafKind = "term" | "bool" | "enum" | "date" | "other";

export function leafKind(columnType: ColumnType): LeafKind {
  switch (columnType) {
    case "ONTOLOGY":
    case "ONTOLOGY_ARRAY":
    case "RADIO":
    case "CHECKBOX":
      return "term";
    case "BOOL":
    case "BOOL_ARRAY":
      return "bool";
    case "ENUM":
    case "ENUM_ARRAY":
      return "enum";
    case "DATE":
    case "DATE_ARRAY":
    case "DATETIME":
    case "DATETIME_ARRAY":
      return "date";
    case "UUID":
    case "UUID_ARRAY":
    case "FILE":
    case "STRING":
    case "STRING_ARRAY":
    case "TEXT":
    case "TEXT_ARRAY":
    case "INT":
    case "INT_ARRAY":
    case "LONG":
    case "LONG_ARRAY":
    case "DECIMAL":
    case "DECIMAL_ARRAY":
    case "PERIOD":
    case "PERIOD_ARRAY":
    case "JSON":
    case "REF":
    case "REF_ARRAY":
    case "REFBACK":
    case "SELECT":
    case "MULTISELECT":
    case "HEADING":
    case "SECTION":
    case "AUTO_ID":
    case "EMAIL":
    case "EMAIL_ARRAY":
    case "HYPERLINK":
    case "HYPERLINK_ARRAY":
    case "NON_NEGATIVE_INT":
    case "NON_NEGATIVE_INT_ARRAY":
      return "other";
  }
}

export function splitLeaf(columns: IColumn[]): {
  leaf: IColumn;
  above: string[];
} {
  const leaf = columns[columns.length - 1];
  if (!leaf) throw new Error("A dashboard dimension needs at least one column");
  return { leaf, above: columns.slice(0, -1).map((column) => column.id) };
}

function keyTail(keyIds: string[], hasName: boolean | undefined): string {
  const keys = keyIds.map((id) => `${KEY_PREFIX}${id}:${id}`);
  const name = hasName && !keyIds.includes("name") ? ["name"] : [];
  return `{${[...keys, ...name].join(" ")}}`;
}

const isOntology = (leaf: IColumn) =>
  leaf.columnType === "ONTOLOGY" || leaf.columnType === "ONTOLOGY_ARRAY";

export function termOrder(leaf: IGroupByColumn, order: DashboardOrder): string {
  const ids = leaf.keyIds ?? ["name"];
  const byLabel = order !== "count";
  const lead = !byLabel
    ? []
    : isOntology(leaf)
    ? [...(order === "ontology" && leaf.hasOrder ? ["order"] : []), "label"]
    : leaf.hasName && !ids.includes("name")
    ? ["name"]
    : [];
  const fields = [...lead, ...ids];
  return `{${fields.map((id) => `${id}:ASC`).join(",")}}`;
}

export function keyValues(keyIds: string[], id: string): unknown[] {
  return keyIds.length > 1 ? JSON.parse(id) : [id];
}

export function leafTail(leaf: IGroupByColumn, order?: DashboardOrder): string {
  switch (leafKind(leaf.columnType)) {
    case "term":
      if (leaf.keyIds) return keyTail(leaf.keyIds, leaf.hasName);
      if (!isOntology(leaf)) return "{name}";
      return order === "ontology" && leaf.hasOrder
        ? "{name label order}"
        : "{name label}";
    case "date":
      return "{name label}";
    case "bool":
    case "enum":
      return "";
    case "other":
      throw new Error(
        `Column ${leaf.id} of type ${leaf.columnType} cannot be a dashboard dimension`
      );
  }
}

export function nestedFilter(
  path: string[],
  value: Record<string, unknown>
): Record<string, unknown> {
  const filter: Record<string, unknown> = {};
  setNestedValue(filter, path, value);
  return filter;
}

export function nullOperator(leaf: IColumn): "_is_null" | "is_null" {
  const kind = leafKind(leaf.columnType);
  if (kind === "other") {
    throw new Error(
      `Column ${leaf.id} of type ${leaf.columnType} cannot be a dashboard dimension`
    );
  }
  return kind === "term" ? "_is_null" : "is_null";
}
