import type { IGridVariable } from "../../../types/variableGrid";
import { cellFromKey, refOf, variableKey } from "./cellKey";

export interface ISelectionSummary {
  cells: number;
  variables: { key: string; label: string }[];
  events: string[];
}

export function selectionSummary(
  selection: ReadonlySet<string>,
  variables: IGridVariable[],
  collectionEvents: string[]
): ISelectionSummary {
  const variableIds = new Set<string>();
  const eventNames = new Set<string>();
  for (const key of selection) {
    const cell = cellFromKey(key);
    variableIds.add(variableKey(cell.variable));
    eventNames.add(cell.collectionEvent);
  }
  const listed: { key: string; label: string }[] = [];
  if (variableIds.size > 0) {
    for (const variable of variables) {
      const key = variableKey(refOf(variable));
      if (variableIds.has(key)) {
        listed.push({ key, label: variable.label ?? variable.name });
      }
    }
  }
  return {
    cells: selection.size,
    variables: listed,
    events: collectionEvents.filter((e) => eventNames.has(e)),
  };
}

const plural = (n: number, one: string, many: string) =>
  `${n} ${n === 1 ? one : many}`;

export function summaryLine(summary: ISelectionSummary): string {
  if (summary.cells === 0) return "Nothing selected yet";
  return `Selected ${plural(
    summary.variables.length,
    "variable",
    "variables"
  )} from ${plural(
    summary.events.length,
    "collection event",
    "collection events"
  )}`;
}
