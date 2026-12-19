import type {
  ColumnListDisplay,
  IRow,
  ITableMetaData,
} from "../../metadata-utils/src/types";
import type { ITitle } from "../app/utils/displayUtils";

export interface ColumnConfig {
  route?: string;
}

export interface TableConfig {
  columns?: Record<string, ColumnConfig>;
}

export interface RecordThrough {
  schemaId: string;
  tableId: string;
  columnId: string;
  filter: Record<string, unknown>;
}

export interface RecordList extends Partial<ITitle> {
  display: ColumnListDisplay;
  schemaId: string;
  tableId: string;
  through: RecordThrough;
  pageSize?: number;
  linkTo?: (row: IRow, table: ITableMetaData) => string;
  rowClick?: (row: IRow) => void;
}
