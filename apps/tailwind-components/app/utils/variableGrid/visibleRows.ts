import type { IGridFilters, IGridVariable } from "../../../types/variableGrid";
import { cellFromKey, refOf, variableKey } from "./cellKey";
import { topicWithDescendants } from "./topicTree";

export const MIN_SEARCH_LENGTH = 3;

function searchableText(variable: IGridVariable, exact: boolean): string[] {
  const nameAndLabel = [variable.name, variable.label];
  const rest = [
    variable.description,
    variable.originalLanguageDescription,
    ...(variable.permittedValues ?? []).map((v) => v.label),
  ];
  return [...nameAndLabel, ...(exact ? [] : rest)].filter(
    (t): t is string => !!t
  );
}

export function isSearching(filters: IGridFilters): boolean {
  return filters.search.trim().length >= MIN_SEARCH_LENGTH;
}

function topicsMatching(filters: IGridFilters, term: string): Set<string> {
  const matched = filters.topicTree
    .filter((t) =>
      [t.name, t.label].some((text) => text?.toLowerCase().includes(term))
    )
    .flatMap((t) => [...topicWithDescendants(t.name, filters.topicTree)]);
  return new Set(matched);
}

function selectedVariableKeys(selection: ReadonlySet<string>): Set<string> {
  return new Set(
    [...selection].map((k) => variableKey(cellFromKey(k).variable))
  );
}

export function visibleRows(
  variables: IGridVariable[],
  filters: IGridFilters
): IGridVariable[] {
  const term = filters.search.trim().toLowerCase();
  const searching = isSearching(filters);
  const topics = filters.topics.length
    ? new Set(
        filters.topics.flatMap((t) => [
          ...topicWithDescendants(t, filters.topicTree),
        ])
      )
    : undefined;
  const { counts } = filters;
  const topicHits =
    searching && filters.matchTopics
      ? topicsMatching(filters, term)
      : undefined;
  const selected = filters.selectedOnly
    ? selectedVariableKeys(filters.selectedOnly)
    : undefined;
  return variables.filter((variable) => {
    if (selected && !selected.has(variableKey(refOf(variable)))) return false;
    if (
      searching &&
      !searchableText(variable, filters.exact).some((t) =>
        t.toLowerCase().includes(term)
      ) &&
      !variable.keywords?.some((k) => topicHits?.has(k.name))
    ) {
      return false;
    }
    if (topics && !variable.keywords?.some((k) => topics.has(k.name))) {
      return false;
    }
    if (filters.hideWithoutData && counts) {
      const row = counts.cells.get(variableKey(refOf(variable)));
      return filters.collectionEvents.some(
        (e) => (row?.get(e)?.kind ?? "noData") !== "noData"
      );
    }
    return true;
  });
}

export function visibleCollectionEvents(
  rows: IGridVariable[],
  filters: IGridFilters
): string[] {
  const { counts } = filters;
  const selection = filters.selectedOnly;
  if (selection) {
    const inRows = new Set(rows.map((r) => variableKey(refOf(r))));
    const selected = new Set<string>();
    for (const key of selection) {
      const cell = cellFromKey(key);
      if (inRows.has(variableKey(cell.variable)))
        selected.add(cell.collectionEvent);
    }
    return filters.collectionEvents.filter((e) => selected.has(e));
  }
  if (!filters.hideWithoutData || !counts) return filters.collectionEvents;
  return filters.collectionEvents.filter((e) =>
    rows.some(
      (row) =>
        (counts.cells.get(variableKey(refOf(row)))?.get(e)?.kind ??
          "noData") !== "noData"
    )
  );
}
