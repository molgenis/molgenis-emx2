import type { ColumnOrderItem } from "../../types/types";

const HIDDEN_PREFIX = "-";

export function parseColumnOrder(param: string): ColumnOrderItem[] {
  return param
    .split(",")
    .filter((part) => part !== "")
    .map((part) =>
      part.startsWith(HIDDEN_PREFIX)
        ? { id: part.slice(HIDDEN_PREFIX.length), visible: false }
        : { id: part, visible: true }
    );
}

export function serializeColumnOrder(columns: ColumnOrderItem[]): string {
  return columns
    .map(({ id, visible }) => (visible ? id : `${HIDDEN_PREFIX}${id}`))
    .join(",");
}
