import type { ColumnListDisplay, IRow } from "../../metadata-utils/src/types";

export interface ColumnConfig {
  route?: string;
}

export interface TableConfig {
  columns?: Record<string, ColumnConfig>;
}

export interface RecordList {
  display: ColumnListDisplay;
  schemaId: string;
  tableId: string;
  filter: Record<string, unknown>;
  pageSize: number;
  titleTemplate?: string;
  titleHeader?: string;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
}
