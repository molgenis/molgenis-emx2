import { computed, ref } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { FilterBarFilters, IFilterValue } from "../../../types/filters";
import type {
  IAppliedFilter,
  IFacetOption,
  IFacetSelection,
} from "../../../types/variableGrid";
import type { CountedOption } from "../../utils/fetchCounts";
import { filterValueToTreeSelection } from "../../utils/filterUtils";

export interface IFacetFiltersConfig {
  sex: IFacetOption[];
  subpopulations: IFacetOption[];
  ageGroups: IFacetOption[];
  collectionEvents: string[];
  ageGroupEvents: string[];
}

export function useFacetFilters(config: IFacetFiltersConfig) {
  const options: Record<string, IFacetOption[]> = {
    sex: config.sex,
    subpopulations: config.subpopulations,
    ageGroup: config.ageGroups,
    collectionEvents: config.collectionEvents.map((name) => ({ name })),
  };
  const enumColumn = (id: string, label: string) =>
    ({ id, label, columnType: "ENUM" } as IColumn);
  const columns = [
    enumColumn("sex", "Sex"),
    enumColumn("subpopulations", "Subpopulation"),
    ...(config.ageGroupEvents.length
      ? [enumColumn("ageGroup", "Age group")]
      : []),
    enumColumn("collectionEvents", "Collection events"),
  ];

  const filterStates = ref(
    new Map<string, IFilterValue>([
      [
        "collectionEvents",
        { operator: "equals", value: [...config.collectionEvents] },
      ],
    ])
  );
  const collapsed = ref(new Set<string>());
  const ageAt = ref(config.ageGroupEvents[0] ?? "");

  function chosen(id: string): string[] {
    const picked = filterValueToTreeSelection(filterStates.value.get(id));
    return (options[id] ?? [])
      .map((o) => o.name)
      .filter((name) => picked.includes(name));
  }

  function setFilter(id: string, value: IFilterValue | null) {
    const next = new Map(filterStates.value);
    if (value === null) next.delete(id);
    else next.set(id, value);
    filterStates.value = next;
  }

  function toggleCollapse(id: string) {
    const next = new Set(collapsed.value);
    if (!next.delete(id)) next.add(id);
    collapsed.value = next;
  }

  const idle = computed(() => false);
  const filters: FilterBarFilters = {
    visibleColumns: computed(() => columns),
    filterStates,
    setFilter,
    removeFilter: (id) => setFilter(id, null),
    getCountedOptions: (id) =>
      computed<CountedOption[]>(() =>
        (options[id] ?? []).map(({ name, label, ontologyTermURI }) => ({
          name,
          label,
          count: 0,
          uri: ontologyTermURI,
        }))
      ),
    isCountLoading: () => idle,
    isSaturated: () => idle,
    hasCountError: () => idle,
    nestedColumnMeta: ref(new Map()),
    toggleCollapse,
    isCollapsed: (id) => collapsed.value.has(id),
  };

  const facets = computed<IFacetSelection>(() => {
    const groups = chosen("ageGroup");
    return {
      sex: chosen("sex"),
      subpopulations: chosen("subpopulations"),
      ...(groups.length && { ageGroup: { groups, at: ageAt.value } }),
    };
  });
  const selectedEvents = computed(() => chosen("collectionEvents"));

  const applied = computed<IAppliedFilter[]>(() =>
    columns.flatMap((column) => {
      const values = chosen(column.id);
      const everyEvent =
        column.id === "collectionEvents" &&
        values.length === config.collectionEvents.length;
      if (values.length === 0 || everyEvent) return [];
      const labels = new Map(
        (options[column.id] ?? []).map((o) => [o.name, o.label ?? o.name])
      );
      return [
        {
          label:
            column.id === "ageGroup"
              ? `Age group at ${ageAt.value}`
              : column.label ?? column.id,
          values: values.map((name) => labels.get(name) ?? name),
        },
      ];
    })
  );

  return { filters, columns, facets, selectedEvents, ageAt, applied };
}
