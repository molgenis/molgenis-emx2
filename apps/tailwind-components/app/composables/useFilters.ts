import {
  ref,
  readonly,
  shallowRef,
  computed,
  watch,
  nextTick,
  toValue,
  type MaybeRefOrGetter,
  type Ref,
  type ComputedRef,
} from "vue";
import { useRoute, useRouter } from "#imports";
import { useDebounceFn } from "@vueuse/core";
import type { IColumn } from "../../../metadata-utils/src/types";
import type {
  ActiveFilter,
  IFilterValue,
  IGraphQLFilter,
  NestedColumnMeta,
} from "../../types/filters";
import { buildGraphQLFilter } from "../utils/buildGqlFilter";
import { formatFilterValue } from "../utils/formatFilterValue";
import {
  computeDefaultFilters,
  enumValueOptions,
  isCountableType,
  isEnumColumnType,
  isExcludedColumn,
  isOntologyColumnType,
} from "../utils/filterUtils";
import { BOOL_LABELS, isBoolColumnType } from "../utils/filterUtils";
import {
  serializeFiltersToUrl,
  parseFiltersFromUrl,
  SEARCH_PARAM,
} from "../utils/filterUrlParams";
import { createFacetLoader } from "../utils/facetLoader";
import {
  fetchCounts,
  GROUP_BY_SATURATION_THRESHOLD,
  type CountedOption,
  type FetchCountsResult,
} from "../utils/fetchCounts";
import { arraysEqual } from "../utils/compare";
import fetchTableMetadata from "./fetchTableMetadata";
import fetchGraphql from "./fetchGraphql";

export const MG_FILTERS_PARAM = "mg_filters";
export const FILTER_DEBOUNCE = 500;
type RouteQuery = Record<
  string,
  string | string[] | (string | null)[] | null | undefined
>;

export interface UseFiltersOptions {
  urlSync?: boolean;
  schemaId: MaybeRefOrGetter<string>;
  tableId: MaybeRefOrGetter<string>;
  debounceMs?: number;
  defaultFilters?: string[];
  defaultCollapsed?: string[];
}

function queryParamsEqual(
  a: Record<string, unknown>,
  b: Record<string, unknown>
): boolean {
  const aKeys = Object.keys(a).filter((k) => a[k] !== undefined);
  const bKeys = Object.keys(b).filter((k) => b[k] !== undefined);
  if (aKeys.length !== bKeys.length) return false;
  return aKeys.every((k) => a[k] === b[k]);
}

export function preserveExternalQueryParams(
  query: RouteQuery,
  cols: IColumn[]
): Record<string, unknown> {
  const columnIds = new Set(cols.map((c) => c.id));
  const preserved: Record<string, unknown> = {};
  for (const [key, value] of Object.entries(query)) {
    if (key === SEARCH_PARAM) continue;
    const firstSegment = key.split(".")[0] ?? key;
    if (columnIds.has(firstSegment)) continue;
    preserved[key] = value;
  }
  return preserved;
}

function filterColumns(rawColumns: IColumn[]): IColumn[] {
  return rawColumns.filter((c) => !isExcludedColumn(c));
}

function buildNestedMeta(labelParts: string[], col: IColumn): NestedColumnMeta {
  return {
    labelParts,
    columnType: col.columnType,
    refTableId: col.refTableId ?? null,
    refSchemaId: col.refSchemaId ?? null,
    allowedValues: col.allowedValues,
  };
}

function mergeWithBaseCounts(
  base: CountedOption[],
  updated: CountedOption[]
): CountedOption[] {
  const updatedMap = new Map<string, CountedOption>(
    updated.map((opt) => [opt.name, opt])
  );
  return base.map((baseOpt) => {
    const match = updatedMap.get(baseOpt.name);
    const mergedChildren =
      baseOpt.children && baseOpt.children.length > 0
        ? mergeWithBaseCounts(baseOpt.children, match?.children ?? [])
        : undefined;
    return {
      ...baseOpt,
      count: match?.count ?? 0,
      ...(mergedChildren !== undefined ? { children: mergedChildren } : {}),
    };
  });
}

function countOptions(options: CountedOption[]): number {
  return options.reduce(
    (total, option) => total + 1 + countOptions(option.children ?? []),
    0
  );
}

export function useFilters(
  rawColumns: Ref<IColumn[]>,
  options: UseFiltersOptions
) {
  const { debounceMs = 300 } = options;
  const schemaId = computed(() => toValue(options.schemaId));
  const tableId = computed(() => toValue(options.tableId));

  const columns = computed(() => filterColumns(rawColumns.value));
  const urlSync = options.urlSync ?? false;

  const route = useRoute();
  const router = useRouter();

  const cachedParsedFilters = shallowRef<Map<string, IFilterValue>>(new Map());
  const cachedParsedSearch = ref("");
  let lastParsedStateKey = "";

  const parsedUrlState = computed(() => {
    if (!urlSync) {
      return {
        filters: cachedParsedFilters.value,
        search: cachedParsedSearch.value,
      };
    }
    const query = route.query;
    const parsed = parseFiltersFromUrl(query, columns.value);
    const stateKey =
      JSON.stringify(
        serializeFiltersToUrl(parsed.filters, parsed.search, columns.value)
      ) +
      "||" +
      columns.value.map((c) => c.id).join(",");
    if (stateKey !== lastParsedStateKey) {
      lastParsedStateKey = stateKey;
      cachedParsedFilters.value = parsed.filters;
      cachedParsedSearch.value = parsed.search;
    }
    return {
      filters: cachedParsedFilters.value,
      search: cachedParsedSearch.value,
    };
  });

  const filterStatesRef = shallowRef<Map<string, IFilterValue>>(new Map());
  const searchValueRef = ref("");

  const filterStates: ComputedRef<Map<string, IFilterValue>> = computed(() =>
    urlSync ? parsedUrlState.value.filters : filterStatesRef.value
  );

  const searchValue: ComputedRef<string> = computed(() =>
    urlSync ? parsedUrlState.value.search : searchValueRef.value
  );

  const defaultFilterIds = computed(() => {
    if (options.defaultFilters && options.defaultFilters.length > 0) {
      return options.defaultFilters;
    }
    return computeDefaultFilters(columns.value);
  });

  function getInitialVisibleFilters(): string[] {
    const urlParam = route.query[MG_FILTERS_PARAM];
    if (typeof urlParam === "string" && urlParam.trim()) {
      return urlParam
        .split(",")
        .map((id) => id.trim())
        .filter(Boolean);
    }
    return [...defaultFilterIds.value];
  }

  const visibleFilterIds = ref<string[]>(getInitialVisibleFilters());
  const userHasCustomized = ref(
    typeof route.query[MG_FILTERS_PARAM] === "string"
  );

  const nestedColumnMeta = ref<Map<string, NestedColumnMeta>>(new Map());

  const visibleColumns = computed<IColumn[]>(() =>
    visibleFilterIds.value.map((id) => {
      const found = columns.value.find((col) => col.id === id);
      if (found) return found;
      const nested = nestedColumnMeta.value.get(id);
      return {
        id,
        label: nested?.labelParts?.join(" / ") ?? "",
        columnType: nested?.columnType ?? "STRING",
        table: tableId.value,
        position: 0,
      } as IColumn;
    })
  );

  const columnTypeMap = computed(() => {
    const map = new Map<string, string>();
    for (const [id, meta] of nestedColumnMeta.value) {
      map.set(id, meta.columnType);
    }
    return map;
  });

  function resolveColumn(columnId: string): IColumn | null {
    const direct = columns.value.find((c) => c.id === columnId);
    if (direct) return direct;
    const nested = nestedColumnMeta.value.get(columnId);
    if (!nested) return null;
    return {
      id: columnId,
      columnType: nested.columnType,
      label: nested.labelParts.join(" / "),
      refTableId: nested.refTableId ?? undefined,
      refSchemaId: nested.refSchemaId ?? undefined,
      refLabel: nested.refLabel ?? undefined,
      allowedValues: nested.allowedValues,
    } as IColumn;
  }

  const collapsed = ref(new Set<string>());

  const collapsedIds = computed(() => collapsed.value);

  function applyDefaultCollapse() {
    if (options.defaultCollapsed) {
      collapsed.value = new Set(options.defaultCollapsed);
      return;
    }
    const ids = visibleFilterIds.value;
    const next = new Set<string>();
    ids.forEach((id, index) => {
      if (index >= 5 && !filterStates.value.has(id)) {
        next.add(id);
      }
    });
    collapsed.value = next;
  }

  const collapsedStorageKey = computed(
    () => `mg_collapsed:${schemaId.value}:${tableId.value}`
  );

  function persistCollapsed(next: Set<string>) {
    if (typeof window === "undefined") return;
    if (next.size === 0) {
      sessionStorage.removeItem(collapsedStorageKey.value);
    } else {
      sessionStorage.setItem(collapsedStorageKey.value, [...next].join(","));
    }
  }

  function toggleCollapse(columnId: string) {
    const next = new Set(collapsed.value);
    if (next.has(columnId)) {
      next.delete(columnId);
    } else {
      next.add(columnId);
    }
    collapsed.value = next;
    persistCollapsed(next);
    if (!next.has(columnId)) updateCounts([columnId]);
  }

  function isCollapsed(columnId: string): boolean {
    return collapsed.value.has(columnId);
  }

  {
    const stored =
      typeof window !== "undefined"
        ? sessionStorage.getItem(collapsedStorageKey.value)
        : null;
    if (stored && stored.trim()) {
      const ids = stored
        .split(",")
        .map((s) => s.trim())
        .filter(Boolean);
      collapsed.value = new Set(ids);
    } else {
      applyDefaultCollapse();
    }
  }

  const countsMap = shallowRef<Map<string, CountedOption[]>>(new Map());
  const loadingSet = shallowRef<Set<string>>(new Set());
  const baseCounts = shallowRef<Map<string, CountedOption[]>>(new Map());
  const saturatedMap = shallowRef<Map<string, boolean>>(new Map());
  const countErrors = ref<Set<string>>(new Set());
  const abortControllers = new Map<string, AbortController>();
  const countedCrossFilters = new Map<string, string>();
  const loadFacet = createFacetLoader(fetchGraphql);

  function buildCrossFilter(excludeColumnId: string): IGraphQLFilter {
    const crossStates = new Map(filterStates.value);
    crossStates.delete(excludeColumnId);
    return buildGraphQLFilter(
      crossStates,
      columns.value,
      searchValue.value,
      columnTypeMap.value
    );
  }

  async function fetchFacetCounts(
    columnId: string,
    filter: IGraphQLFilter,
    signal: AbortSignal
  ): Promise<FetchCountsResult> {
    const options = await loadFacet({
      schemaId: schemaId.value,
      tableId: tableId.value,
      paths: [columnId],
      filter,
      signal,
    });
    return {
      options,
      saturated: countOptions(options) >= GROUP_BY_SATURATION_THRESHOLD,
    };
  }

  async function fetchColumnCounts(columnId: string, useBase = false) {
    const col = resolveColumn(columnId);
    const columnType = col?.columnType ?? null;
    if (!columnType || !isCountableType(columnType)) return;

    const prior = abortControllers.get(columnId);
    if (prior) prior.abort();
    const controller = new AbortController();
    abortControllers.set(columnId, controller);

    const newLoading = new Set(loadingSet.value);
    newLoading.add(columnId);
    loadingSet.value = newLoading;

    const clearedErrors = new Set(countErrors.value);
    clearedErrors.delete(columnId);
    countErrors.value = clearedErrors;

    try {
      const crossFilter = useBase ? {} : buildCrossFilter(columnId);
      countedCrossFilters.set(columnId, JSON.stringify(crossFilter));
      let fetchFailed = false;
      const signalledFetcher = async (
        sId: string,
        query: string,
        variables: any
      ): Promise<any> => {
        try {
          return await fetchGraphql(sId, query, variables, {
            signal: controller.signal,
          });
        } catch (e: any) {
          if (!controller.signal.aborted) fetchFailed = true;
          throw e;
        }
      };

      const result: FetchCountsResult = isOntologyColumnType(columnType)
        ? await fetchFacetCounts(columnId, crossFilter, controller.signal)
        : await fetchCounts(
            schemaId.value,
            tableId.value,
            columnId,
            columnType,
            crossFilter,
            signalledFetcher,
            col?.refTableId ?? null,
            col?.refSchemaId ?? null,
            col?.refLabel ?? col?.refLabelDefault ?? null
          );

      if (controller.signal.aborted) return;

      if (fetchFailed) {
        countedCrossFilters.delete(columnId);
        countErrors.value = new Set(countErrors.value).add(columnId);
      } else {
        const { options: results, saturated } = result;

        const newSaturated = new Map(saturatedMap.value);
        newSaturated.set(columnId, saturated);
        saturatedMap.value = newSaturated;

        const baseForMerge = useBase
          ? undefined
          : baseCounts.value.get(columnId);
        let merged = results;
        if (baseForMerge && baseForMerge.length > 0) {
          merged = mergeWithBaseCounts(baseForMerge, results);
        }

        const newCounts = new Map(countsMap.value);
        newCounts.set(columnId, merged);
        countsMap.value = newCounts;

        if (useBase) {
          const newBase = new Map(baseCounts.value);
          newBase.set(columnId, results);
          baseCounts.value = newBase;
        }
      }
    } catch (err: any) {
      if (!controller.signal.aborted) {
        console.error(`fetchColumnCounts failed for ${columnId}:`, err);
        countedCrossFilters.delete(columnId);
        countErrors.value = new Set(countErrors.value).add(columnId);
      }
    } finally {
      if (abortControllers.get(columnId) === controller) {
        abortControllers.delete(columnId);
        const newLoading = new Set(loadingSet.value);
        newLoading.delete(columnId);
        loadingSet.value = newLoading;
      }
    }
  }

  function isCountable(columnId: string): boolean {
    const columnType = resolveColumn(columnId)?.columnType;
    return columnType !== undefined && isCountableType(columnType);
  }

  function hasOutdatedCounts(columnId: string): boolean {
    return (
      countedCrossFilters.get(columnId) !==
      JSON.stringify(buildCrossFilter(columnId))
    );
  }

  /**
   * Counts the options of the expanded filters that are not up to date. Counts without any filter come
   * first, because these determine which options exist. Filters with a selection need those options to
   * label the selection, also when collapsed.
   */
  async function updateCounts(columnIds: string[]) {
    const countable = columnIds.filter(isCountable);
    await Promise.all(
      countable
        .filter(
          (id) =>
            !baseCounts.value.has(id) &&
            (!isCollapsed(id) || filterStates.value.has(id))
        )
        .map((id) => fetchColumnCounts(id, true))
    );
    await Promise.all(
      countable
        .filter(
          (id) =>
            baseCounts.value.has(id) &&
            !isCollapsed(id) &&
            hasOutdatedCounts(id)
        )
        .map((id) => fetchColumnCounts(id, false))
    );
  }

  const debouncedRefetchCounts = useDebounceFn(
    () => updateCounts(visibleFilterIds.value),
    debounceMs
  );

  watch(filterStates, () => {
    if (baseCounts.value.size > 0) {
      debouncedRefetchCounts();
    }
  });

  watch(searchValue, () => {
    if (baseCounts.value.size > 0) {
      debouncedRefetchCounts();
    }
  });

  watch(nestedColumnMeta, (meta) =>
    updateCounts(visibleFilterIds.value.filter((id) => meta.has(id)))
  );

  const countedOptionsCache = new Map<string, ComputedRef<CountedOption[]>>();
  const countLoadingCache = new Map<string, ComputedRef<boolean>>();
  const saturatedCache = new Map<string, ComputedRef<boolean>>();
  const countErrorCache = new Map<string, ComputedRef<boolean>>();

  function getCountedOptions(columnId: string): ComputedRef<CountedOption[]> {
    if (!countedOptionsCache.has(columnId))
      countedOptionsCache.set(
        columnId,
        computed(() => {
          const column = resolveColumn(columnId);
          return column && isEnumColumnType(column.columnType)
            ? enumValueOptions(column.allowedValues)
            : countsMap.value.get(columnId) ?? [];
        })
      );
    return countedOptionsCache.get(columnId)!;
  }

  function isCountLoading(columnId: string): ComputedRef<boolean> {
    if (!countLoadingCache.has(columnId))
      countLoadingCache.set(
        columnId,
        computed(() => loadingSet.value.has(columnId))
      );
    return countLoadingCache.get(columnId)!;
  }

  function isSaturated(columnId: string): ComputedRef<boolean> {
    if (!saturatedCache.has(columnId))
      saturatedCache.set(
        columnId,
        computed(() => saturatedMap.value.get(columnId) === true)
      );
    return saturatedCache.get(columnId)!;
  }

  function hasCountError(columnId: string): ComputedRef<boolean> {
    if (!countErrorCache.has(columnId))
      countErrorCache.set(
        columnId,
        computed(() => countErrors.value.has(columnId))
      );
    return countErrorCache.get(columnId)!;
  }

  function pruneVisibleByBaseCount() {
    if (userHasCustomized.value) return;
    visibleFilterIds.value = visibleFilterIds.value.filter((id) => {
      const colType = resolveColumn(id)?.columnType ?? null;
      if (!colType || !isCountableType(colType)) return true;
      const base = baseCounts.value.get(id);
      if (!base) return true;
      const totalCount = base.reduce(
        (sum, opt) => (opt.name === "_null_" ? sum : sum + opt.count),
        0
      );
      return totalCount > 0;
    });
  }

  async function initializeCountsForColumns(cols: IColumn[]) {
    if (cols.length === 0 || baseCounts.value.size > 0) return;
    if (!userHasCustomized.value && visibleFilterIds.value.length === 0) {
      visibleFilterIds.value = [...defaultFilterIds.value];
      if (collapsed.value.size === 0) applyDefaultCollapse();
    }
    await updateCounts(visibleFilterIds.value);
    pruneVisibleByBaseCount();
  }

  watch(columns, initializeCountsForColumns, { immediate: true });

  function updateUrl(newFilters: Map<string, IFilterValue>, newSearch: string) {
    if (!urlSync) return;
    const filterParams = serializeFiltersToUrl(
      newFilters,
      newSearch,
      columns.value
    );
    const preserved = preserveExternalQueryParams(route.query, columns.value);
    if (userHasCustomized.value) {
      preserved[MG_FILTERS_PARAM] = visibleFilterIds.value.join(",");
    } else {
      const mgFiltersParam = route.query[MG_FILTERS_PARAM];
      if (mgFiltersParam !== undefined) {
        preserved[MG_FILTERS_PARAM] = mgFiltersParam;
      }
    }
    const nextQuery = { ...preserved, ...filterParams } as Record<
      string,
      string
    >;
    if (queryParamsEqual(nextQuery, route.query)) return;
    router.replace({ query: nextQuery });
  }

  function commit(newFilters: Map<string, IFilterValue>, newSearch: string) {
    if (urlSync) {
      updateUrl(newFilters, newSearch);
    } else {
      filterStatesRef.value = newFilters;
      searchValueRef.value = newSearch;
    }
  }

  function setFilter(columnId: string, value: IFilterValue | null) {
    const current = new Map(filterStates.value);
    if (value === null) {
      current.delete(columnId);
    } else {
      current.set(columnId, value);
    }
    commit(current, searchValue.value);
  }

  function removeFilter(columnId: string) {
    setFilter(columnId, null);
  }

  function setSearch(value: string) {
    commit(filterStates.value, value);
  }

  function clearFilters() {
    commit(new Map(), "");
  }

  function toggleFilter(columnId: string) {
    userHasCustomized.value = true;
    if (visibleFilterIds.value.includes(columnId)) {
      visibleFilterIds.value = visibleFilterIds.value.filter(
        (id) => id !== columnId
      );
      removeFilter(columnId);
    } else {
      visibleFilterIds.value = [...visibleFilterIds.value, columnId];
      updateCounts([columnId]);
    }
  }

  function resetFilters() {
    clearFilters();
    userHasCustomized.value = false;
    visibleFilterIds.value = [...defaultFilterIds.value];
    pruneVisibleByBaseCount();
    updateCounts(visibleFilterIds.value);
    if (urlSync) {
      const currentQuery = { ...route.query };
      delete currentQuery[MG_FILTERS_PARAM];
      router.replace({ query: currentQuery });
    }
  }

  const gqlFilter = computed<IGraphQLFilter>(() =>
    buildGraphQLFilter(
      filterStates.value,
      columns.value,
      searchValue.value,
      columnTypeMap.value
    )
  );

  function buildActiveFilterEntry(
    columnId: string,
    filterValue: IFilterValue
  ): ActiveFilter | null {
    const column = resolveColumn(columnId);
    const optionLabels = column
      ? buildLabelMap(column, baseCounts.value.get(columnId) ?? null)
      : {};
    const { displayValue, values } = formatFilterValue(
      filterValue,
      optionLabels
    );
    if (!displayValue) return null;
    const nested = nestedColumnMeta.value.get(columnId);
    const labelParts = nested?.labelParts ?? [
      column?.label || column?.id || columnId,
    ];
    return {
      columnId,
      labelParts,
      displayValue,
      values,
    };
  }

  const activeFilters = computed<ActiveFilter[]>(() =>
    [...filterStates.value.entries()]
      .map(([columnId, filterValue]) =>
        buildActiveFilterEntry(columnId, filterValue)
      )
      .filter((entry): entry is ActiveFilter => entry !== null)
  );

  function registerNestedColumn(id: string, meta: NestedColumnMeta) {
    const next = new Map(nestedColumnMeta.value);
    next.set(id, meta);
    nestedColumnMeta.value = next;
  }

  async function fetchTableColumns(
    sId: string,
    tId: string
  ): Promise<IColumn[]> {
    try {
      const meta = await fetchTableMetadata(sId, tId);
      return meta.columns ?? [];
    } catch (e) {
      console.error("Failed to fetch table columns:", e);
      return [];
    }
  }

  async function resolveDottedId(
    id: string,
    segments: string[]
  ): Promise<void> {
    let currentCols: IColumn[] = rawColumns.value;
    let currentSchemaId = schemaId.value;
    const labelParts: string[] = [];

    for (let i = 0; i < segments.length; i++) {
      const seg = segments[i]!;
      const col = currentCols.find((c) => c.id === seg);
      if (!col) return;
      labelParts.push(col.label || col.id);

      if (i === segments.length - 1) {
        registerNestedColumn(id, buildNestedMeta(labelParts, col));
        return;
      }
      if (!col.refTableId) return;
      const nextSchemaId = col.refSchemaId || currentSchemaId;
      currentCols = await fetchTableColumns(nextSchemaId, col.refTableId);
      currentSchemaId = nextSchemaId;
    }
  }

  async function hydrateNestedFilters() {
    const dottedIds = visibleFilterIds.value.filter(
      (id) => id.includes(".") && !nestedColumnMeta.value.has(id)
    );
    if (dottedIds.length === 0) return;
    await Promise.all(
      dottedIds.map((id) => resolveDottedId(id, id.split(".")))
    );
  }

  watch(
    visibleFilterIds,
    async (ids) => {
      if (ids.some((id) => id.includes("."))) {
        await hydrateNestedFilters();
      }
    },
    { immediate: true }
  );

  watch(rawColumns, async (cols) => {
    if (cols.length === 0) return;
    const hasUnresolvedDotted = visibleFilterIds.value.some(
      (id) => id.includes(".") && !nestedColumnMeta.value.has(id)
    );
    if (hasUnresolvedDotted) {
      await hydrateNestedFilters();
    }
  });

  watch(defaultFilterIds, (newDefaults) => {
    if (userHasCustomized.value) return;
    visibleFilterIds.value = [...newDefaults];
  });

  watch(visibleFilterIds, async (newIds) => {
    if (!userHasCustomized.value) return;
    const isDefault = arraysEqual(newIds, defaultFilterIds.value);
    await nextTick();
    if (!urlSync) return;
    const currentQuery = { ...route.query };
    if (isDefault || newIds.length === 0) {
      delete currentQuery[MG_FILTERS_PARAM];
    } else {
      currentQuery[MG_FILTERS_PARAM] = newIds.join(",");
    }
    router.replace({ query: currentQuery });
  });

  function clearCounts() {
    for (const controller of abortControllers.values()) controller.abort();
    abortControllers.clear();
    countedCrossFilters.clear();
    countsMap.value = new Map();
    baseCounts.value = new Map();
    saturatedMap.value = new Map();
    loadingSet.value = new Set();
    countErrors.value = new Set();
    countedOptionsCache.clear();
    countLoadingCache.clear();
    saturatedCache.clear();
    countErrorCache.clear();
  }

  watch(
    [() => toValue(options.schemaId), () => toValue(options.tableId)],
    () => {
      userHasCustomized.value = false;
      filterStatesRef.value = new Map();
      searchValueRef.value = "";
      nestedColumnMeta.value = new Map();
      collapsed.value = new Set();
      clearCounts();
      visibleFilterIds.value = [...defaultFilterIds.value];
      if (urlSync) {
        const currentQuery = { ...route.query };
        delete currentQuery[MG_FILTERS_PARAM];
        delete currentQuery[SEARCH_PARAM];
        router.replace({ query: currentQuery });
      }
    }
  );

  return {
    filterStates,
    searchValue,
    gqlFilter,
    activeFilters,
    setFilter,
    setSearch,
    clearFilters,
    removeFilter,
    columns,
    visibleFilterIds,
    userHasCustomized: readonly(userHasCustomized),
    visibleColumns,
    toggleFilter,
    resetFilters,
    getCountedOptions,
    isCountLoading,
    isSaturated,
    hasCountError,
    nestedColumnMeta,
    registerNestedColumn,
    schemaId,
    tableId,
    toggleCollapse,
    isCollapsed,
  };
}

export function buildLabelMap(
  column: IColumn,
  counted: CountedOption[] | undefined | null
): Record<string, string> {
  if (isBoolColumnType(column.columnType)) {
    return { ...BOOL_LABELS };
  }

  if (!counted || counted.length === 0) {
    return {};
  }

  if (
    column.columnType === "ONTOLOGY" ||
    column.columnType === "ONTOLOGY_ARRAY"
  ) {
    return flattenOntologyTree(counted);
  }

  if (column.columnType === "RADIO" || column.columnType === "CHECKBOX") {
    return flattenRefOptions(counted);
  }

  return {};
}

function flattenOntologyTree(nodes: CountedOption[]): Record<string, string> {
  const map: Record<string, string> = {};
  collectOntologyNodes(nodes, map);
  return map;
}

function collectOntologyNodes(
  nodes: CountedOption[],
  map: Record<string, string>
): void {
  for (const node of nodes) {
    map[node.name] = node.label ?? node.name;
    if (node.children && node.children.length > 0) {
      collectOntologyNodes(node.children, map);
    }
  }
}

function flattenRefOptions(options: CountedOption[]): Record<string, string> {
  const map: Record<string, string> = {};
  for (const option of options) {
    if (option.keyObject !== undefined) {
      map[JSON.stringify(option.keyObject)] = option.name;
    } else {
      map[option.name] = option.label ?? option.name;
    }
  }
  return map;
}
