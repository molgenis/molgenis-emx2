import type { ComputedRef, MaybeRef } from "vue";
export type KeyObject = {
  [key: string]: KeyObject | string;
};

export interface ISetting {
  key: string;
  value: string;
}

export type HeadingType = "HEADING" | "SECTION";

export type CellValueType =
  | "BOOL"
  | "BOOL_ARRAY"
  | "UUID"
  | "UUID_ARRAY"
  | "FILE"
  | "STRING"
  | "STRING_ARRAY"
  | "TEXT"
  | "TEXT_ARRAY"
  | "INT"
  | "INT_ARRAY"
  | "LONG"
  | "LONG_ARRAY"
  | "DECIMAL"
  | "DECIMAL_ARRAY"
  | "DATE"
  | "DATE_ARRAY"
  | "DATETIME"
  | "DATETIME_ARRAY"
  | "PERIOD"
  | "PERIOD_ARRAY"
  | "JSON"
  | "REF"
  | "REF_ARRAY"
  | "REFBACK"
  | "RADIO"
  | "SELECT"
  | "HEADING"
  | "SECTION"
  | "AUTO_ID"
  | "ONTOLOGY"
  | "ONTOLOGY_ARRAY"
  | "EMAIL"
  | "EMAIL_ARRAY"
  | "HYPERLINK"
  | "HYPERLINK_ARRAY"
  | "NON_NEGATIVE_INT"
  | "NON_NEGATIVE_INT_ARRAY"
  | "CHECKBOX"
  | "MULTISELECT"
  | "ENUM"
  | "ENUM_ARRAY"
  | "MODULE"
  | "MODULE_ARRAY";

export type ColumnType = CellValueType | HeadingType;
export const COLUMN_ROW_DISPLAYS = [
  "TITLE",
  "SUBTITLE",
  "DESCRIPTION",
  "LOGO",
  "DETAIL",
  "HIDDEN",
] as const;
export const COLUMN_LIST_DISPLAYS = [
  "TABLE",
  "CARDS",
  "LIST",
  "LINKS",
  "BULLETS",
] as const;
export const COLUMN_DISPLAYS = [
  ...COLUMN_ROW_DISPLAYS,
  ...COLUMN_LIST_DISPLAYS,
] as const;
export type ColumnRowDisplay = (typeof COLUMN_ROW_DISPLAYS)[number];
export type ColumnListDisplay = (typeof COLUMN_LIST_DISPLAYS)[number];
export type ColumnDisplay = ColumnRowDisplay | ColumnListDisplay;
export function isListDisplay(
  display?: ColumnDisplay
): display is ColumnListDisplay {
  return COLUMN_LIST_DISPLAYS.some((layout) => layout === display);
}
export interface IColumn {
  columnType: ColumnType;
  id: columnId;
  label: string;
  section?: string;
  heading?: string;
  computed?: string;
  conditions?: string[];
  description?: string;
  formLabel?: string;
  key?: number;
  position?: number;
  readonly?: string;
  refBackId?: string;
  refLabel?: string;
  refLabelDefault?: string;
  refLinkId?: string;
  refSchemaId?: string; //should always be provided when refTableId is set even if in same schema
  refTableId?: string;
  cascadeDelete?: boolean;
  required?: string | boolean;
  semantics?: string[];
  validation?: string;
  visible?: string;
  display?: ColumnDisplay;
  table?: string;
  name?: string;
  inherited?: boolean;
  defaultValue?: string;
  allowedValues?: string[];
}

export interface IRefColumn extends IColumn {
  refTableId: string;
  refSchemaId: string;
  refLabel?: string;
  refLabelDefault?: string;
  refLinkId?: string;
}

export interface ITableMetaData {
  id: string;
  schemaId: string;
  name: string;
  label: string;
  rowLabelTemplate?: string;
  description?: string;
  tableType: TableType;
  inheritNames?: string[];
  columns: IColumn[];
  semantics?: string[];
  settings?: ISetting[];
}

export interface ISchemaMetaData {
  id: string;
  label: string;
  description?: string;
  tables: ITableMetaData[];
}

export interface IFieldError {
  message: string;
}

interface LegendItem {
  id: string;
  label: string;
  type: HeadingType;
  errorCount?: MaybeRef<number>;
  isVisible?: MaybeRef<boolean>;
  isActive?: ComputedRef<boolean> | boolean;
}
export interface LegendSection extends LegendItem {
  type: "SECTION";
  headers: LegendHeading[];
}
export interface LegendHeading extends LegendItem {
  type: "HEADING";
}

export type columnId = string;
export type columnValue =
  | string
  | string[]
  | number
  | number[]
  | boolean
  | null
  | undefined
  | columnValueObject
  | columnValueObject[]
  | fileValue;

export type nonEmptyColumnValue = Exclude<columnValue, null | undefined>;

export type recordValue = Record<string, columnValue>;

export interface columnValueObject {
  [x: string]: columnValue;
}

export function isColumnValueObject(
  value: columnValue
): value is columnValueObject {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

export function isColumnValueObjectArray(
  value: columnValue
): value is columnValueObject[] {
  return (
    Array.isArray(value) &&
    value.every(
      (item) =>
        typeof item === "object" && item !== null && !Array.isArray(item)
    )
  );
}

export type fileValue = {
  id: string;
  size: number;
  filename: string;
  extension: string;
  url: string;
};

export function isFileValue(value: columnValue): value is fileValue {
  return (
    typeof value === "object" &&
    value !== null &&
    !Array.isArray(value) &&
    "id" in value &&
    "size" in value &&
    "filename" in value &&
    "extension" in value &&
    "url" in value
  );
}

export type IInputValue = string | number | boolean;

export type IInputValueLabel = {
  value: IInputValue | IInputValue[] | null;
  label?: string;
};

export type IRow = Record<columnId, columnValue>;

// An IRow with front-end specific properties adorned to it. These properties are not part of the data model and are used for front-end purposes only.
export type TableRow = IRow & {
  _rowId: Record<string, columnValue>;
  _rowIdString: string;
  mg_roles?: string[];
};

export type DateValue = Date | string | undefined | null;

export type TaskStatus =
  | "WAITING"
  | "RUNNING"
  | "COMPLETED"
  | "SKIPPED"
  | "WARNING"
  | "ERROR"
  | "UNKNOWN"
  | "CANCELLED";

export interface Task {
  id?: string;
  description: string;
  status: TaskStatus;
  subTasks?: Task[];
}

export interface TaskResponse {
  data: {
    _tasks: {
      id: string;
      description: string;
      status: TaskStatus;
    }[];
  };
}

export type TruncateStatus =
  | "REQUEST_CONFIRMATION"
  | "RUNNING"
  | "COMPLETED"
  | "FAILED";

export type TableType = "ONTOLOGIES" | "DATA" | "MODULE";
