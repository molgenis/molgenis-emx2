import type { ColumnListDisplay, IRow } from "../../metadata-utils/src/types";
import type { ITitle } from "../app/utils/displayUtils";

export interface ColumnConfig {
  route?: string;
}

export interface TableConfig {
  columns?: Record<string, ColumnConfig>;
}

export interface RecordList extends Partial<ITitle> {
  display: ColumnListDisplay;
  schemaId: string;
  tableId: string;
  filter: Record<string, unknown>;
  pageSize: number;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
}
