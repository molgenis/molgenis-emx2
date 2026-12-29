import type {
  columnValue,
  IColumn,
  IRow,
} from "../../../metadata-utils/src/types";
import { firstTemplate, titleOfColumns, titleText } from "./displayUtils";
import { flattenObject } from "./flattenObject";

export function recordTitle(
  columns: IColumn[],
  rowData: IRow | null,
  template?: string
): string {
  const text = titleText(
    rowData,
    firstTemplate([titleOfColumns(columns)?.titleTemplate, template])
  );
  if (text) return text;
  return columns
    .filter((column) => column.key === 1)
    .map((column) => keyValueText(rowData?.[column.id]))
    .filter(Boolean)
    .join(" - ");
}

function keyValueText(value: columnValue): string {
  if (value === null || value === undefined) {
    return "";
  }
  return typeof value === "object"
    ? flattenObject(value).trim()
    : String(value);
}
