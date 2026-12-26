import type {
  CheckState,
  ICartGroup,
  ICell,
  IGridVariable,
  IGridView,
  ITopic,
  IVariableRef,
  SelectionScope,
} from "../../../types/variableGrid";
import {
  cellFromKey,
  cellKey,
  exactNumber,
  formatNumber,
  refOf,
  variableKey,
  topicWithDescendants,
} from "./rows";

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
    case "parent":
      return refs((v) => v.parentVariable?.name === scope.parent);
    case "parentEvent": {
      const topics =
        scope.topic === undefined
          ? undefined
          : topicWithDescendants(scope.topic, view.topics);
      return refs(
        (v) =>
          v.parentVariable?.name === scope.parent &&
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
    case "parentEvent":
      return [scope.collectionEvent];
    case "row":
    case "topic":
    case "parent":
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

export function groupCart(
  selection: ReadonlySet<string>,
  variables: IGridVariable[],
  topics: ITopic[],
  collectionEvents: string[]
): ICartGroup[] {
  const selected = new Map<
    string,
    { variable: IVariableRef; events: string[] }
  >();
  for (const key of selection) {
    const cell = cellFromKey(key);
    const id = variableKey(cell.variable);
    const entry = selected.get(id) ?? { variable: cell.variable, events: [] };
    entry.events.push(cell.collectionEvent);
    selected.set(id, entry);
  }
  const rank = (event: string) => {
    const i = collectionEvents.indexOf(event);
    return i < 0 ? collectionEvents.length : i;
  };
  for (const { events } of selected.values()) {
    events.sort((a, b) => rank(a) - rank(b));
  }

  const known = new Set(topics.map((t) => t.name));
  const groups = new Map<string | undefined, ICartGroup>(
    [...topics.map((t) => t.name), undefined].map((topic) => [
      topic,
      { topic, variables: [] },
    ])
  );
  const listed = new Set<string>();
  for (const variable of variables) {
    const id = variableKey(refOf(variable));
    const events = selected.get(id)?.events;
    if (!events) continue;
    listed.add(id);
    const own = (variable.keywords ?? [])
      .map((k) => k.name)
      .filter((name) => known.has(name));
    groups.get(own[0])!.variables.push({
      variable: refOf(variable),
      collectionEvents: events,
    });
  }
  for (const [id, { variable, events }] of selected) {
    if (!listed.has(id)) {
      groups
        .get(undefined)!
        .variables.push({ variable, collectionEvents: events });
    }
  }
  return [...groups.values()].filter((g) => g.variables.length > 0);
}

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

const plural = (n: number, one: string, many: string, exact: boolean) =>
  `${exact ? exactNumber(n) : formatNumber(n)} ${n === 1 ? one : many}`;

export function summaryLine(summary: ISelectionSummary, exact = false): string {
  if (summary.cells === 0) return "Nothing selected yet";
  return `Selected ${plural(
    summary.variables.length,
    "variable",
    "variables",
    exact
  )} from ${plural(
    summary.events.length,
    "collection event",
    "collection events",
    exact
  )}`;
}
