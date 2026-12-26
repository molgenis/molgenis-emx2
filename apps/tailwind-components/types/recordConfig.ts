import type {
  ColumnListDisplay,
  IRow,
  ITableMetaData,
} from "../../metadata-utils/src/types";
import type { ITitle } from "../app/utils/displayUtils";

export interface IColumnConfig {
  route?: string;
}

export interface ITableConfig {
  columns?: Record<string, IColumnConfig>;
}

export interface IRecordThrough {
  schemaId: string;
  tableId: string;
  columnId: string;
  filter: Record<string, unknown>;
}

export interface IRecordList extends Partial<ITitle> {
  display: ColumnListDisplay;
  schemaId: string;
  tableId: string;
  through: IRecordThrough;
  pageSize?: number;
  linkTo?: (row: IRow, table: ITableMetaData) => string;
  rowClick?: (row: IRow) => void;
}
