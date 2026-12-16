import type { columnValue, IColumn } from "../../../metadata-utils/src/types";
import { columnValueToString } from "./columnValueToString";

export function cellText(column: IColumn, value: columnValue): string {
  if (value === null || value === undefined) {
    return "";
  }
  if (Array.isArray(value)) {
    return value
      .map((item) => cellText(column, item as columnValue))
      .join(", ");
  }
  if (typeof value === "object") {
    const template = column.refLabel || column.refLabelDefault || "";
    return columnValueToString(value, template) ?? "";
  }
  return String(value);
}
