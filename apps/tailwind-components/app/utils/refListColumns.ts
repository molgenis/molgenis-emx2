import type {
  IColumn,
  ITableMetaData,
} from "../../../metadata-utils/src/types";

export function refListColumns(
  metadata: ITableMetaData,
  refColumns: string[] = []
): IColumn[] {
  return refColumns
    .map((columnId) =>
      metadata.columns.find((column) => column.id === columnId)
    )
    .filter((column): column is IColumn => column !== undefined);
}
