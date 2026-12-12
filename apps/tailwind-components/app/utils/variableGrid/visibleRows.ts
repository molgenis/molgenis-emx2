import type { IGridFilters, IGridVariable } from "../../../types/variableGrid";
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

export function visibleRows(
  variables: IGridVariable[],
  filters: IGridFilters
): IGridVariable[] {
  const term = filters.search.trim().toLowerCase();
  const searching = term.length >= MIN_SEARCH_LENGTH;
  const topics = filters.topic
    ? topicWithDescendants(filters.topic, filters.topics)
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
      const row = counts.cells.get(variable.name);
      return filters.collectionEvents.some(
        (e) => (row?.get(e)?.kind ?? "noData") !== "noData"
      );
    }
    return true;
  });
}
