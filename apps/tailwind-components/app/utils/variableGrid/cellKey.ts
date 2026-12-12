import type { ICell } from "../../../types/variableGrid";

export function cellKey(cell: ICell): string {
  return JSON.stringify({
    variable: cell.variable,
    collectionEvent: cell.collectionEvent,
  });
}
