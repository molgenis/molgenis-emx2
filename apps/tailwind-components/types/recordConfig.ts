import type { RowLabel } from "../app/utils/displayUtils";
import type {
  ColumnDisplay,
  IColumn,
  IRow,
} from "../../metadata-utils/src/types";

export interface ColumnConfig {
  route?: string;
}

export interface TableConfig {
  columns?: Record<string, ColumnConfig>;
}

export interface ListSeed {
  rows: IRow[];
  count: number;
}

export interface RecordList {
  layout: ColumnDisplay;
  schemaId: string;
  tableId: string;
  filter: Record<string, unknown>;
  pageSize: number;
  columns?: IColumn[];
  seed?: ListSeed;
  rowLabel?: RowLabel;
  linkTo?: (row: IRow) => string;
}
