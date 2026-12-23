import type { IGraphQLFilter } from "../../../tailwind-components/types/filters";
import type { FacetRequest } from "../../../tailwind-components/app/utils/facetLoader";
import type { CountedOption } from "../../../tailwind-components/app/utils/fetchCounts";
import type {
  IFilter,
  IOntologyFilter,
  IOntologyRespItem,
} from "../../interfaces/types";
import { addClauses, buildQueryFilter } from "./buildQueryFilter";

/** Describes which rows the options of a filter are counted in. */
export interface CountedTable {
  schemaId: string;
  tableId: string;
  /** Clauses that always apply on the page, next to the filters of the visitor */
  scope: Record<string, any>[];
}

/**
 * The count of an option has to equal the number of results after selecting it. The other filters
 * therefore apply, but the selection in the filter itself does not: its options are alternatives.
 */
export function buildFacetRequest(
  filters: IFilter[],
  filter: IOntologyFilter,
  { schemaId, tableId, scope }: CountedTable
): FacetRequest {
  const otherFilters = buildQueryFilter(
    filters.filter(({ id }) => id !== filter.id)
  );
  const { buildFilterFunction } = filter.config;

  return {
    schemaId,
    tableId,
    paths: getFacetPaths(filter),
    // Conditions on a sub table at the top level apply to the same sub table row as the facet.
    // A custom filter function adds a separate clause, so there they must not be tied to that row.
    filter: (buildFilterFunction
      ? { _and: [otherFilters, ...scope] }
      : addClauses(otherFilters, scope)) as IGraphQLFilter,
  };
}

function getFacetPaths({ config }: IOntologyFilter): string[] {
  if (config.facetPaths) return config.facetPaths;
  return [
    config.filterTable
      ? `${config.filterTable}.${config.columnId}`
      : `${config.columnId}`,
  ];
}

export function findMissingNames(
  options: CountedOption[],
  names: string[]
): string[] {
  const available = new Set<string>();
  const collect = (option: CountedOption) => {
    available.add(option.name);
    option.children?.forEach(collect);
  };
  options.forEach(collect);
  return names.filter((name) => !available.has(name));
}

/**
 * Adds selected terms without results to the options, so they can still be deselected. A term below
 * another selected term is left out: it is part of that selection.
 */
export function addTermsWithoutResults(
  options: CountedOption[],
  terms: IOntologyRespItem[],
  selected: string[]
): CountedOption[] {
  const missing = new Set(findMissingNames(options, selected));
  const added = terms.filter(
    ({ name, parent }) =>
      missing.has(name) && !(parent && selected.includes(parent.name))
  );
  if (added.length === 0) return options;

  const parentNames = added.flatMap(({ parent }) => parent?.name ?? []);
  const absentParents = new Set(findMissingNames(options, parentNames));
  const toOption = (term: IOntologyRespItem): CountedOption => ({
    name: term.name,
    label: term.label,
    description: term.definition,
    count: 0,
    children: [],
  });
  const withAddedChildren = (option: CountedOption): CountedOption => ({
    ...option,
    children: [
      ...(option.children ?? []).map(withAddedChildren),
      ...added
        .filter(({ parent }) => parent?.name === option.name)
        .map(toOption),
    ],
  });

  return [
    ...options.map(withAddedChildren),
    ...added
      .filter(({ parent }) => !parent || absentParents.has(parent.name))
      .map(toOption),
  ];
}
