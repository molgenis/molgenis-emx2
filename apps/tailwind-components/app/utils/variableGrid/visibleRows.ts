import type { IGridFilters, IGridVariable } from "../../../types/variableGrid";
import { refOf, variableKey } from "./cellKey";
import { topicWithDescendants } from "./topicTree";

const MIN_SEARCH_LENGTH = 3;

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
  return variables.filter((variable) => {
    if (
      searching &&
      !searchableText(variable, filters.exact).some((t) =>
        t.toLowerCase().includes(term)
      )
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
  if (!filters.hideWithoutData || !counts) return filters.collectionEvents;
  return filters.collectionEvents.filter((e) =>
    rows.some(
      (row) =>
        (counts.cells.get(variableKey(refOf(row)))?.get(e)?.kind ??
          "noData") !== "noData"
    )
  );
}
