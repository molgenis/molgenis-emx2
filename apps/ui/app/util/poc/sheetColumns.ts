import type {
  CellValueType,
  IColumn,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import { joinRefs, type IRefTarget } from "./sheetRefs";

export type SheetCellKind =
  | "text"
  | "number"
  | "bool"
  | "date"
  | "enum"
  | "ref"
  | "refs"
  | "complex";

export interface ISheetColumn {
  id: string;
  label: string;
  kind: SheetCellKind;
  column: IColumn;
  key: boolean;
  required: boolean;
  refKeyId?: string;
  refTarget?: IRefTarget;
}

const NUMBER_TYPES: CellValueType[] = [
  "INT",
  "LONG",
  "DECIMAL",
  "NON_NEGATIVE_INT",
];
const DATE_TYPES: CellValueType[] = ["DATE", "DATETIME"];
const TEXT_TYPES: CellValueType[] = [
  "STRING",
  "TEXT",
  "EMAIL",
  "HYPERLINK",
  "UUID",
  "AUTO_ID",
  "PERIOD",
];
const REF_TYPES: CellValueType[] = ["REF", "RADIO", "SELECT", "ONTOLOGY"];
const REFS_TYPES: CellValueType[] = [
  "REF_ARRAY",
  "CHECKBOX",
  "MULTISELECT",
  "ONTOLOGY_ARRAY",
];

export function kindOf(column: IColumn): SheetCellKind {
  const type = column.columnType as CellValueType;
  if (NUMBER_TYPES.includes(type)) return "number";
  if (DATE_TYPES.includes(type)) return "date";
  if (TEXT_TYPES.includes(type)) return "text";
  if (type === "BOOL") return "bool";
  if (type === "ENUM") return "enum";
  if (REF_TYPES.includes(type)) return "ref";
  if (REFS_TYPES.includes(type)) return "refs";
  return "complex";
}

/**
 * A reference can be edited when the referred table, in this or another schema, has a single key
 * column that is not itself a reference. Other references stay read-only in the sheet.
 */
export function sheetColumns(
  table: ITableMetaData,
  tablesBySchema: Record<string, ITableMetaData[]> = {}
): ISheetColumn[] {
  return table.columns
    .filter(
      (column) =>
        !["HEADING", "SECTION", "REFBACK"].includes(column.columnType) &&
        !column.id.startsWith("mg_")
    )
    .map((column) => ({
      id: column.id,
      label: column.label || column.id,
      kind: kindOf(column),
      column,
      key: column.key === 1,
      required: column.required === true || column.required === "true",
    }))
    .map((sheetColumn) => {
      if (sheetColumn.kind !== "ref" && sheetColumn.kind !== "refs")
        return sheetColumn;
      const schemaId = sheetColumn.column.refSchemaId || table.schemaId;
      const refTable = tablesBySchema[schemaId]?.find(
        (candidate) => candidate.id === sheetColumn.column.refTableId
      );
      const keys = refTable?.columns.filter((column) => column.key === 1) ?? [];
      const onlyKey = keys.length === 1 ? keys[0] : undefined;
      if (
        !refTable ||
        !onlyKey ||
        ["REF", "ONTOLOGY"].includes(onlyKey.columnType)
      ) {
        return { ...sheetColumn, kind: "complex" as const };
      }
      return {
        ...sheetColumn,
        refKeyId: onlyKey.id,
        refTarget: {
          schemaId,
          tableId: refTable.id,
          keyId: onlyKey.id,
          isOntology: refTable.tableType === "ONTOLOGIES",
          labelTemplate:
            sheetColumn.column.refLabel || sheetColumn.column.refLabelDefault,
        },
      };
    });
}

export function referredSchemaIds(table: ITableMetaData): string[] {
  return [
    ...new Set(
      table.columns
        .map((column) => column.refSchemaId)
        .filter(
          (schemaId): schemaId is string =>
            !!schemaId && schemaId !== table.schemaId
        )
    ),
  ];
}

/** Shows a value from the JSON rows API as the text of a cell. */
export function toCellText(value: unknown, column?: ISheetColumn): string {
  if (value === null || value === undefined) return "";
  if (column?.kind === "refs" && Array.isArray(value)) {
    return joinRefs(value.map((item) => toCellText(item)));
  }
  if (Array.isArray(value))
    return value.map((item) => toCellText(item)).join(", ");
  if (typeof value === "object") {
    const record = value as Record<string, unknown>;
    if ("filename" in record) return String(record.filename ?? "");
    return Object.values(record)
      .map((item) => toCellText(item))
      .join(" / ");
  }
  return String(value);
}
