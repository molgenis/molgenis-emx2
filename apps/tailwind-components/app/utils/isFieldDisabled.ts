import type {
  columnValue,
  ColumnMetadata,
} from "../../../metadata-utils/src/types";

export function isFieldDisabled(
  rowKey: Record<string, columnValue>,
  column: ColumnMetadata
) {
  const hasPkey = rowKey && rowKey[column.id] && column.key === 1;
  return (
    column.readonly === "true" ||
    hasPkey ||
    column.columnType === "AUTO_ID" ||
    !!column.computed?.trim()
  );
}
