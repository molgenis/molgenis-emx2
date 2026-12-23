import type { IColumn, columnValue } from "../../../metadata-utils/src/types";
import type { IFilterValue } from "../../types/filters";
import type { CountedOption } from "./fetchCounts";

export const BOOL_LABELS: Record<string, string> = {
  true: "Yes",
  false: "No",
  _null_: "Not set",
};

export const REF_EXPANDABLE_TYPES = new Set([
  "REF",
  "REF_ARRAY",
  "SELECT",
  "MULTISELECT",
  "REFBACK",
]);

export const COUNTABLE_TYPES = new Set([
  "ONTOLOGY",
  "ONTOLOGY_ARRAY",
  "BOOL",
  "BOOL_ARRAY",
  "RADIO",
  "CHECKBOX",
  "REF",
  "REF_ARRAY",
  "REFBACK",
  "SELECT",
  "MULTISELECT",
]);

const REF_FILTER_TYPES = new Set([
  "RADIO",
  "CHECKBOX",
  "REF",
  "REF_ARRAY",
  "REFBACK",
  "SELECT",
  "MULTISELECT",
]);

const isRefFilterType = (columnType: string): boolean =>
  REF_FILTER_TYPES.has(columnType);

export const RANGE_TYPES = new Set([
  "INT",
  "INT_ARRAY",
  "DECIMAL",
  "DECIMAL_ARRAY",
  "LONG",
  "LONG_ARRAY",
  "NON_NEGATIVE_INT",
  "NON_NEGATIVE_INT_ARRAY",
  "DATE",
  "DATE_ARRAY",
  "DATETIME",
  "DATETIME_ARRAY",
]);

const EXCLUDED_COLUMN_TYPES = new Set(["HEADING", "SECTION", "FILE"]);

const DEFAULT_FILTER_TYPES = new Set([
  "ONTOLOGY",
  "ONTOLOGY_ARRAY",
  "RADIO",
  "SELECT",
  "ENUM",
  "ENUM_ARRAY",
]);

export const trimmedTerms = (terms: string[]): string[] =>
  terms.map((term) => term.trim()).filter((term) => term !== "");

export const nonEmptyRanges = (
  ranges: [columnValue, columnValue][]
): [columnValue, columnValue][] =>
  ranges.filter(([min, max]) =>
    [min, max].some((bound) => bound != null && bound !== "")
  );

export const TEXT_FILTER_TYPES = new Set([
  "STRING",
  "STRING_ARRAY",
  "TEXT",
  "EMAIL",
  "HYPERLINK",
  "AUTO_ID",
  "TEXT_ARRAY",
  "EMAIL_ARRAY",
  "HYPERLINK_ARRAY",
]);

export const isBoolColumnType = (columnType: string): boolean =>
  columnType === "BOOL" || columnType === "BOOL_ARRAY";

export const isEnumColumnType = (columnType: string): boolean =>
  columnType === "ENUM" || columnType === "ENUM_ARRAY";

export const enumValueOptions = (
  allowedValues: string[] | undefined
): CountedOption[] => (allowedValues ?? []).map((name) => ({ name, count: 0 }));

export const isCountableType = (columnType: string): boolean =>
  COUNTABLE_TYPES.has(columnType);

export const isOntologyColumnType = (columnType: string): boolean =>
  columnType === "ONTOLOGY" || columnType === "ONTOLOGY_ARRAY";

export const isRangeType = (columnType: string): boolean =>
  RANGE_TYPES.has(columnType);

export function isRefExpandable(ct: string): boolean {
  return REF_EXPANDABLE_TYPES.has(ct);
}

export function navDepth(ct: string): 1 | 2 {
  if (ct === "REF" || ct === "SELECT") return 2;
  return 1;
}

export function shouldExcludeSelfRef(
  col: IColumn,
  parentTableId: string
): boolean {
  return col.refTableId === parentTableId;
}

export function isExcludedColumn(col: IColumn): boolean {
  return EXCLUDED_COLUMN_TYPES.has(col.columnType) || col.id.startsWith("mg_");
}

export function computeDefaultFilters(columns: IColumn[]): string[] {
  return columns
    .filter(
      (col) =>
        !isExcludedColumn(col) && DEFAULT_FILTER_TYPES.has(col.columnType)
    )
    .map((col) => col.id);
}

export function treeSelectionToFilterValue(
  selected: string[],
  column: IColumn,
  options: CountedOption[]
): IFilterValue | undefined {
  if (selected.length === 0) return undefined;

  if (
    isRefFilterType(column.columnType) &&
    options.length > 0 &&
    options[0]?.keyObject !== undefined
  ) {
    const firstKey = options[0].keyObject!;
    const keyNames = Object.keys(firstKey);
    const isComposite = keyNames.length > 1;
    const isSingleNonNameKey = keyNames.length === 1 && keyNames[0] !== "name";
    if (isComposite || isSingleNonNameKey) {
      const optionsByName = new Map(
        options.map((option) => [option.name, option])
      );
      const values = selected.map((name) => {
        const option = optionsByName.get(name);
        return (option?.keyObject ?? { name }) as Record<string, unknown>;
      });
      return { operator: "equals", value: values as columnValue };
    }
  }

  return { operator: "equals", value: selected };
}

export function filterValueToTreeSelection(
  filterValue: IFilterValue | undefined,
  options?: CountedOption[]
): string[] {
  if (!filterValue || filterValue.operator !== "equals") return [];
  const val = filterValue.value;
  if (!Array.isArray(val)) {
    if (typeof val === "string") return [val];
    return [];
  }
  return val
    .filter((value) => value !== null && value !== undefined)
    .map((value) => {
      if (typeof value === "object" && value !== null) {
        if (options) {
          const matchingOption = options.find((option) =>
            keyObjectsEqual(option.keyObject, value)
          );
          if (matchingOption) return matchingOption.name;
        }
        const values = Object.values(value as Record<string, unknown>);
        return values.length === 1
          ? String(values[0])
          : values.map(String).join(", ");
      }
      return String(value);
    });
}

function keyObjectsEqual(
  first: Record<string, unknown> | undefined,
  second: Record<string, unknown>
): boolean {
  if (!first) {
    return false;
  }

  const firstEntries = Object.entries(first);
  const secondEntries = Object.entries(second);

  if (firstEntries.length !== secondEntries.length) {
    return false;
  } else {
    return firstEntries.every(
      ([key, value]) => Object.hasOwn(second, key) && second[key] === value
    );
  }
}
