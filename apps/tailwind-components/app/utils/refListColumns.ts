import type {
  IColumn,
  ITableMetaData,
} from "../../../metadata-utils/src/types";

const NOT_LISTED_TYPES = ["HEADING", "SECTION", "FILE"];

export function refListColumns(metadata: ITableMetaData): IColumn[] {
  return (metadata.columns ?? []).filter(
    (column) =>
      !NOT_LISTED_TYPES.includes(column.columnType) &&
      !column.id.startsWith("mg_")
  );
}
