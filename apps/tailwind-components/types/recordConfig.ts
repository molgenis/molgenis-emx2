import type { RowLabel } from "../app/utils/displayUtils";
import type { ColumnListDisplay, IRow } from "../../metadata-utils/src/types";

export interface ColumnConfig {
  route?: string;
}

export interface TableConfig {
  columns?: Record<string, ColumnConfig>;
}

export interface RecordList {
  layout: ColumnListDisplay;
  schemaId: string;
  tableId: string;
  filter: Record<string, unknown>;
  pageSize: number;
  rowLabel?: RowLabel;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
}
