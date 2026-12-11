/** Keeps the column order, including hidden columns, in the URL. */
import type { IColumnOrderItem } from "../../types/types";

const HIDDEN_PREFIX = "-";

export function parseColumnOrder(param: string): IColumnOrderItem[] {
  return param
    .split(",")
    .filter(Boolean)
    .map((part) =>
      part.startsWith(HIDDEN_PREFIX)
        ? { id: part.slice(HIDDEN_PREFIX.length), visible: false }
        : { id: part, visible: true }
    );
}

export function serializeColumnOrder(columns: IColumnOrderItem[]): string {
  return columns
    .map(({ id, visible }) => (visible ? id : `${HIDDEN_PREFIX}${id}`))
    .join(",");
}
