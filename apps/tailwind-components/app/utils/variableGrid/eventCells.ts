import type { Count, IGridVariable } from "../../../types/variableGrid";
import { cellKey } from "./cellKey";

const keys = new WeakMap<IGridVariable, Map<string, string>>();

function keyOf(variable: IGridVariable, event: string): string {
  let byEvent = keys.get(variable);
  if (!byEvent) {
    byEvent = new Map();
    keys.set(variable, byEvent);
  }
  let key = byEvent.get(event);
  if (key === undefined) {
    key = cellKey({
      variable: { table: variable.table.name, name: variable.name },
      collectionEvent: event,
    });
    byEvent.set(event, key);
  }
  return key;
}

export function eventCellKeys(
  rows: IGridVariable[],
  event: string,
  cells: ReadonlyMap<string, ReadonlyMap<string, Count>>,
  idOf: (variable: IGridVariable) => string
): string[] {
  const out: string[] = [];
  for (const variable of rows) {
    const kind = cells.get(idOf(variable))?.get(event)?.kind ?? "noData";
    if (kind !== "noData") out.push(keyOf(variable, event));
  }
  return out;
}
