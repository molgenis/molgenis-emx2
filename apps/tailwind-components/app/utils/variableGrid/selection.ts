import type {
  CheckState,
  ICell,
  IGridVariable,
  IGridView,
  SelectionScope,
} from "../../../types/variableGrid";
import { cellKey } from "./cellKey";
import { topicWithDescendants } from "./topicTree";

function variablesInScope(
  scope: SelectionScope,
  view: IGridView
): IGridVariable[] {
  switch (scope.kind) {
    case "cell":
      return view.variables.filter((v) => v.name === scope.cell.variable);
    case "row":
      return view.variables.filter((v) => v.name === scope.variable);
    case "topic": {
      const topics = topicWithDescendants(scope.topic, view.topics);
      return view.variables.filter((v) =>
        v.keywords?.some((k) => topics.has(k.name))
      );
    }
    case "set":
      return view.variables.filter((v) => v.variableSet?.name === scope.set);
    case "column":
    case "all":
    case "everything":
      return view.variables;
  }
}

function eventsInScope(scope: SelectionScope, view: IGridView): string[] {
  switch (scope.kind) {
    case "cell":
      return [scope.cell.collectionEvent];
    case "column":
      return [scope.collectionEvent];
    case "row":
    case "topic":
    case "set":
    case "all":
    case "everything":
      return view.collectionEvents;
  }
}

export function cellsInScope(scope: SelectionScope, view: IGridView): ICell[] {
  const ignoreHiding = scope.kind === "everything";
  const events = eventsInScope(scope, view).filter(
    (e) => ignoreHiding || view.visibleCollectionEvents.has(e)
  );
  const cells: ICell[] = [];
  for (const variable of variablesInScope(scope, view)) {
    if (!ignoreHiding && !view.visibleVariables.has(variable.name)) continue;
    const row = view.counts.cells.get(variable.name);
    for (const collectionEvent of events) {
      if ((row?.get(collectionEvent)?.kind ?? "noData") !== "noData") {
        cells.push({ variable: variable.name, collectionEvent });
      }
    }
  }
  return cells;
}

export function checkState(
  selection: ReadonlySet<string>,
  scope: SelectionScope,
  view: IGridView
): CheckState {
  const cells = cellsInScope(scope, view);
  const selected = cells.filter((c) => selection.has(cellKey(c))).length;
  if (selected === 0) return "unchecked";
  return selected === cells.length ? "checked" : "indeterminate";
}

export function toggleScope(
  selection: ReadonlySet<string>,
  scope: SelectionScope,
  view: IGridView
): ReadonlySet<string> {
  const keys = cellsInScope(scope, view).map(cellKey);
  const next = new Set(selection);
  const clear = checkState(selection, scope, view) === "checked";
  for (const key of keys) {
    if (clear) next.delete(key);
    else next.add(key);
  }
  return next;
}
