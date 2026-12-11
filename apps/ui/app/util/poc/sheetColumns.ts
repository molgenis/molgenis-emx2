import type {
  CellValueType,
  IColumn,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";

export type SheetCellKind = "text" | "number" | "bool" | "date" | "enum" | "ref" | "complex";

export interface ISheetColumn {
  id: string;
  label: string;
  kind: SheetCellKind;
  column: IColumn;
  key: boolean;
  required: boolean;
}

const NUMBER_TYPES: CellValueType[] = ["INT", "LONG", "DECIMAL", "NON_NEGATIVE_INT"];
const DATE_TYPES: CellValueType[] = ["DATE", "DATETIME"];
const TEXT_TYPES: CellValueType[] = ["STRING", "TEXT", "EMAIL", "HYPERLINK", "UUID", "AUTO_ID", "PERIOD"];
const REF_TYPES: CellValueType[] = ["REF", "RADIO", "SELECT", "ONTOLOGY"];

export function kindOf(column: IColumn): SheetCellKind {
  const type = column.columnType as CellValueType;
  if (NUMBER_TYPES.includes(type)) return "number";
  if (DATE_TYPES.includes(type)) return "date";
  if (TEXT_TYPES.includes(type)) return "text";
  if (type === "BOOL") return "bool";
  if (type === "ENUM") return "enum";
  if (REF_TYPES.includes(type)) return "ref";
  return "complex";
}

export function sheetColumns(table: ITableMetaData): ISheetColumn[] {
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
    }));
}

/** Shows a value from the JSON rows API as the text of a cell. */
export function toCellText(value: unknown): string {
  if (value === null || value === undefined) return "";
  if (Array.isArray(value)) return value.map(toCellText).join(", ");
  if (typeof value === "object") {
    const record = value as Record<string, unknown>;
    if ("filename" in record) return String(record.filename ?? "");
    return Object.values(record).map(toCellText).join(" / ");
  }
  return String(value);
}
