import type {
  CheckState,
  ICell,
  IGridVariable,
  IGridView,
  IVariableRef,
  SelectionScope,
} from "../../../types/variableGrid";
import { cellKey, refOf, variableKey } from "./cellKey";
import { topicWithDescendants } from "./topicTree";

function variablesInScope(
  scope: SelectionScope,
  view: IGridView
): IVariableRef[] {
  const refs = (keep: (v: IGridVariable) => boolean | undefined) =>
    view.variables.filter(keep).map(refOf);
  switch (scope.kind) {
    case "cell":
      return [scope.cell.variable];
    case "row":
      return [scope.variable];
    case "topic":
    case "topicEvent": {
      const topics = topicWithDescendants(scope.topic, view.topics);
      return refs((v) => v.keywords?.some((k) => topics.has(k.name)));
    }
    case "set":
      return refs((v) => v.variableSet?.name === scope.set);
    case "setEvent": {
      const topics =
        scope.topic === undefined
          ? undefined
          : topicWithDescendants(scope.topic, view.topics);
      return refs(
        (v) =>
          v.variableSet?.name === scope.set &&
          (topics === undefined || v.keywords?.some((k) => topics.has(k.name)))
      );
    }
    case "column":
    case "all":
    case "everything":
      return refs(() => true);
  }
}

function eventsInScope(scope: SelectionScope, view: IGridView): string[] {
  switch (scope.kind) {
    case "cell":
      return [scope.cell.collectionEvent];
    case "column":
    case "topicEvent":
    case "setEvent":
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
    const id = variableKey(variable);
    if (!ignoreHiding && !view.visibleVariables.has(id)) continue;
    const row = view.counts.cells.get(id);
    for (const collectionEvent of events) {
      if ((row?.get(collectionEvent)?.kind ?? "noData") !== "noData") {
        cells.push({ variable, collectionEvent });
      }
    }
  }
  return cells;
}

export function stateOf(
  selection: ReadonlySet<string>,
  keys: string[]
): CheckState {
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

export function toggleKeys(
  selection: ReadonlySet<string>,
  keys: string[]
): ReadonlySet<string> {
  const clear = stateOf(selection, keys) === "checked";
  const next = new Set(selection);
  for (const key of keys) {
    if (clear) next.delete(key);
    else next.add(key);
  }
  return next;
}

export function toggleScope(
  selection: ReadonlySet<string>,
  scope: SelectionScope,
  view: IGridView
): ReadonlySet<string> {
  return toggleKeys(selection, cellsInScope(scope, view).map(cellKey));
}
