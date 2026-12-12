import type { ICell } from "../../../types/variableGrid";

export function cellKey(cell: ICell): string {
  return JSON.stringify({
    variable: cell.variable,
    collectionEvent: cell.collectionEvent,
  });
}

export function cellFromKey(key: string): ICell {
  const parsed: unknown = JSON.parse(key);
  if (
    typeof parsed === "object" &&
    parsed !== null &&
    "variable" in parsed &&
    typeof parsed.variable === "string" &&
    "collectionEvent" in parsed &&
    typeof parsed.collectionEvent === "string"
  ) {
    return {
      variable: parsed.variable,
      collectionEvent: parsed.collectionEvent,
    };
  }
  throw new Error(`Not a cell key: ${key}`);
}
