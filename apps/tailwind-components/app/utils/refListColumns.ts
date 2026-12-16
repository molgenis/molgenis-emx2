import type {
  IColumn,
  ITableMetaData,
} from "../../../metadata-utils/src/types";

export function refListColumns(metadata: ITableMetaData): IColumn[] {
  return (metadata.columns ?? [])
    .filter((column) => (column.key ?? 0) > 0 && !column.id.startsWith("mg_"))
    .sort(
      (a, b) =>
        (a.key ?? 0) - (b.key ?? 0) || (a.position ?? 0) - (b.position ?? 0)
    );
}
