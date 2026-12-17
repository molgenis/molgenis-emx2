import type { ColumnOrderItem } from "../../types/types";

const HIDDEN_COLUMN_PREFIX = "-";

export function columnOrderFromUrlParam(param: string): ColumnOrderItem[] {
  return param
    .split(",")
    .filter((part) => part !== "")
    .map((part) =>
      part.startsWith(HIDDEN_COLUMN_PREFIX)
        ? { id: part.slice(HIDDEN_COLUMN_PREFIX.length), visible: false }
        : { id: part, visible: true }
    );
}

export function columnOrderToUrlParam(
  columnsIncludingHidden: ColumnOrderItem[]
): string {
  return columnsIncludingHidden
    .map(({ id, visible }) => (visible ? id : `${HIDDEN_COLUMN_PREFIX}${id}`))
    .join(",");
}
