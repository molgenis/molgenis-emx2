import type {
  IFilter,
  ISearchFilter,
  IConditionsFilter,
  IRefArrayFilterCustomConfig,
  IFilterCondition,
} from "../../interfaces/types";

import { isConditionFilter } from "./filterUtils";

/** Matches the terms and everything below them in the ontology. */
export const matchTerms = (conditions: IFilterCondition[]) => ({
  _match_any_including_children: conditions.map(({ name }) => name),
});

const buildCondition = (filter: IConditionsFilter) =>
  filter.config.type === "ONTOLOGY"
    ? matchTerms(filter.conditions)
    : { equals: filter.conditions };

const buildFilterVariables = (filters: IConditionsFilter[]) => {
  const filtersVariables = filters.reduce<
    Record<string, Record<string, any | string> | string>
  >((accum, filter) => {
    if (
      // @ts-ignore
      (filter.config.columnId ||
        (filter.config as IRefArrayFilterCustomConfig).buildFilterFunction) &&
      filter?.conditions?.length
    ) {
      if (filter.config.filterTable) {
        if (!accum[filter.config.filterTable]) {
          accum[filter.config.filterTable] = {};
        }
        // @ts-ignore
        accum[filter.config.filterTable][filter.config.columnId] =
          buildCondition(filter);
      } else if (
        (filter.config as IRefArrayFilterCustomConfig).buildFilterFunction
      ) {
        const buildFilterFunction = (
          filter.config as IRefArrayFilterCustomConfig
        ).buildFilterFunction;
        if (buildFilterFunction) {
          accum = buildFilterFunction(accum, filter.conditions);
        }
      } else {
        // @ts-ignore
        accum[filter.config.columnId] = buildCondition(filter);
      }
    }

    return accum;
  }, {});

  return filtersVariables;
};

/** Adds clauses that all have to match, next to the filter that is already there. */
export const addClauses = (
  filter: Record<string, any>,
  clauses: Record<string, any>[]
): Record<string, any> =>
  clauses.length > 0
    ? { ...filter, _and: [...(filter._and ?? []), ...clauses] }
    : filter;

export const buildQueryFilter = (filters: IFilter[]) => {
  // build the active (non search) filters
  const conditionsFilters = filters.filter(isConditionFilter);

  let filterBuilder = buildFilterVariables(conditionsFilters);
  const searchFilter = filters.find((f) => f.config.type === "SEARCH");
  if (searchFilter?.search) {
    if ((searchFilter as ISearchFilter).config.searchTables) {
      // add the search to the filters
      filterBuilder = {
        ...filterBuilder,
        ...{ _or: [{ _search: searchFilter.search }] },
      };
    } else {
      // add the search to the filters
      filterBuilder = {
        ...filterBuilder,
        ...{ _search: searchFilter.search },
      };
    }

    // expand the search to the sub tables
    (searchFilter as ISearchFilter).config.searchTables?.forEach((sub) => {
      // @ts-ignore
      filterBuilder["_or"].push({ [sub]: { _search: searchFilter.search } });
    });
  }
  return filterBuilder;
};
