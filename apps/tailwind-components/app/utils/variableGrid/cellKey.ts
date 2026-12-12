import type {
  ICell,
  IGridVariable,
  IVariableRef,
} from "../../../types/variableGrid";

export function variableKey(variable: IVariableRef): string {
  return JSON.stringify({ table: variable.table, name: variable.name });
}

export function refOf(variable: IGridVariable): IVariableRef {
  return { table: variable.table.name, name: variable.name };
}

export function cellKey(cell: ICell): string {
  return JSON.stringify({
    variable: { table: cell.variable.table, name: cell.variable.name },
    collectionEvent: cell.collectionEvent,
  });
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

export function cellFromKey(key: string): ICell {
  const parsed: unknown = JSON.parse(key);
  if (isRecord(parsed) && isRecord(parsed.variable)) {
    const { table, name } = parsed.variable;
    const { collectionEvent } = parsed;
    if (
      typeof table === "string" &&
      typeof name === "string" &&
      typeof collectionEvent === "string"
    ) {
      return { variable: { table, name }, collectionEvent };
    }
  }
  throw new Error(`Not a cell key: ${key}`);
}
