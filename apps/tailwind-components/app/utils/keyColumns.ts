import type {
  IColumn,
  ITableMetaData,
} from "../../../metadata-utils/src/types";

export function keyColumns(table: ITableMetaData): IColumn[] {
  return table.columns.filter((column) => column.key === 1);
}
