import type {
  CheckState,
  ICell,
  IGridVariable,
  IGridView,
  SelectionScope,
} from "../../../types/variableGrid";
import { cellKey } from "./cellKey";
import { topicWithDescendants } from "./topicTree";

function variablesInScope(scope: SelectionScope, view: IGridView): string[] {
  const names = (keep: (v: IGridVariable) => boolean | undefined) =>
    view.variables.filter(keep).map((v) => v.name);
  switch (scope.kind) {
    case "cell":
      return [scope.cell.variable];
    case "row":
      return [scope.variable];
    case "topic": {
      const topics = topicWithDescendants(scope.topic, view.topics);
      return names((v) => v.keywords?.some((k) => topics.has(k.name)));
    }
    case "set":
      return names((v) => v.variableSet?.name === scope.set);
    case "column":
    case "all":
    case "everything":
      return names(() => true);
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
    if (!ignoreHiding && !view.visibleVariables.has(variable)) continue;
    const row = view.counts.cells.get(variable);
    for (const collectionEvent of events) {
      if ((row?.get(collectionEvent)?.kind ?? "noData") !== "noData") {
        cells.push({ variable, collectionEvent });
      }
    }
  }
  return cells;
}

function stateOf(selection: ReadonlySet<string>, keys: string[]): CheckState {
  const selected = keys.filter((k) => selection.has(k)).length;
  if (selected === 0) return "unchecked";
  return selected === keys.length ? "checked" : "indeterminate";
}

export function checkState(
  selection: ReadonlySet<string>,
  scope: SelectionScope,
  view: IGridView
): CheckState {
  return stateOf(selection, cellsInScope(scope, view).map(cellKey));
}

export function toggleScope(
  selection: ReadonlySet<string>,
  scope: SelectionScope,
  view: IGridView
): ReadonlySet<string> {
  const keys = cellsInScope(scope, view).map(cellKey);
  const clear = stateOf(selection, keys) === "checked";
  const next = new Set(selection);
  for (const key of keys) {
    if (clear) next.delete(key);
    else next.add(key);
  }
  return next;
}
