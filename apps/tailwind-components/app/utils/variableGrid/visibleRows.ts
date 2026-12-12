import type { IGridFilters, IGridVariable } from "../../../types/variableGrid";
import { topicWithDescendants } from "./topicTree";

const MIN_SEARCH_LENGTH = 3;

function searchPredicate(
  search: string,
  exact: boolean
): ((text: string) => boolean) | undefined {
  const term = search.trim().toLowerCase();
  if (term.length < MIN_SEARCH_LENGTH) return undefined;
  if (!exact) return (text) => text.toLowerCase().includes(term);
  const escaped = term.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const whole = new RegExp(
    `(?<![\\p{L}\\p{N}])${escaped}(?![\\p{L}\\p{N}])`,
    "iu"
  );
  return (text) => whole.test(text);
}

function searchableText(variable: IGridVariable): string[] {
  return [
    variable.name,
    variable.label,
    variable.description,
    ...(variable.permittedValues ?? []).map((v) => v.label),
  ].filter((t): t is string => !!t);
}

export function visibleRows(
  variables: IGridVariable[],
  filters: IGridFilters
): IGridVariable[] {
  const matches = searchPredicate(filters.search, filters.exact);
  const topics = filters.topic
    ? topicWithDescendants(filters.topic, filters.topics)
    : undefined;
  const { counts } = filters;
  return variables.filter((variable) => {
    if (matches && !searchableText(variable).some(matches)) return false;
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
