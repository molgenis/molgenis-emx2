import type { RowLabel } from "../app/utils/displayUtils";
import type {
  ColumnListDisplay,
  IColumn,
  IRow,
} from "../../metadata-utils/src/types";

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
  columns?: IColumn[];
  rowLabel?: RowLabel;
  linkTo?: (row: IRow) => string;
}
