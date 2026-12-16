import type {
  IColumn,
  ITableMetaData,
} from "../../../metadata-utils/src/types";

const MAX_LIST_COLUMNS = 3;
const NOT_LISTED_TYPES = ["HEADING", "SECTION", "FILE", "REFBACK"];

export function refListColumns(metadata: ITableMetaData): IColumn[] {
  return (metadata.columns ?? [])
    .filter(
      (column) =>
        !NOT_LISTED_TYPES.includes(column.columnType) &&
        !column.id.startsWith("mg_")
    )
    .slice(0, MAX_LIST_COLUMNS);
}
