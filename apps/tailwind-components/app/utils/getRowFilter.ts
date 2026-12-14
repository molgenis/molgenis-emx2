import type { ColumnMetadata } from "../../../metadata-utils/src";
import type { IRow } from "../../../metadata-utils/src/types";

export function getRowFilter(
  columns: ColumnMetadata[],
  rowId: IRow
): Record<string, any> {
  return columns
    ?.filter((column: ColumnMetadata) => column.key === 1)
    .reduce((accum: any, column: ColumnMetadata) => {
      accum[column.id] = { equals: rowId[column.id] };
      return accum;
    }, {});
}
