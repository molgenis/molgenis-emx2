<template>
  <div class="p-6">
    <h2 class="text-2xl font-bold text-title-contrast mb-6">
      Filter System Demo
    </h2>

    <label class="flex items-center gap-2 mb-4 text-sm text-title-contrast">
      <input type="checkbox" v-model="showCountError" />
      Simulate count-fetch failure on "species"
    </label>

    <div class="flex gap-6">
      <Sidebar :collapsed="false" :active-filter-count="0">
        <FilterSidebarContent
          :filters="mockFilters"
          :columns="columns"
          schema-id="demo"
          table-id="Samples"
        />
      </Sidebar>

      <div class="flex-1 min-w-0">
        <FilterActiveFilters
          :filters="mockFilters.activeFilters.value"
          @remove="mockFilters.removeFilter"
          @clear-all="mockFilters.clearFilters"
        />

        <div
          class="rounded border border-input bg-content p-4 min-h-48 flex items-center justify-center text-disabled text-sm"
        >
          Table content area — apply filters to update the query below
        </div>

        <div class="mt-4 rounded border border-input bg-content p-4">
          <div class="text-xs font-semibold text-record-label mb-2 uppercase">
            gqlFilter
          </div>
          <pre class="text-xs text-record-value overflow-auto max-h-64">{{
            JSON.stringify(mockFilters.gqlFilter.value, null, 2)
          }}</pre>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed } from "vue";
import type { ColumnMetadata } from "../../../../metadata-utils/src/types";
import type {
  UseFilters,
  IFilterValue,
  ActiveFilter,
  IGraphQLFilter,
} from "../../../types/filters";
import type { CountedOption } from "../../utils/fetchCounts";
import Sidebar from "../../components/Sidebar.vue";
import FilterSidebarContent from "../../components/filter/SidebarContent.vue";
import FilterActiveFilters from "../../components/filter/ActiveFilters.vue";
import { buildGraphQLFilter } from "../../utils/buildGqlFilter";
import { formatFilterValue } from "../../utils/formatFilterValue";
import { buildLabelMap } from "../../composables/useFilters";

const columns: ColumnMetadata[] = [
  {
    id: "species",
    name: "species",
    label: "Species",
    columnType: "ONTOLOGY",
    table: "Samples",
    position: 1,
  } as ColumnMetadata,
  {
    id: "available",
    name: "available",
    label: "Available",
    columnType: "BOOL",
    table: "Samples",
    position: 2,
  } as ColumnMetadata,
  {
    id: "status",
    name: "status",
    label: "Status",
    columnType: "CHECKBOX",
    table: "Samples",
    position: 3,
  } as ColumnMetadata,
  {
    id: "age",
    name: "age",
    label: "Age (years)",
    columnType: "INT",
    table: "Samples",
    position: 4,
  } as ColumnMetadata,
  {
    id: "name",
    name: "name",
    label: "Name",
    columnType: "STRING",
    table: "Samples",
    position: 5,
  } as ColumnMetadata,
  {
    id: "owner",
    name: "owner",
    label: "Owner",
    columnType: "REF",
    refTableId: "Persons",
    table: "Samples",
    position: 6,
  } as ColumnMetadata,
];

const mockCounts: Record<string, CountedOption[]> = {
  "owner.city": [
    { name: "amsterdam", label: "Amsterdam", count: 34, overlap: 0 },
    { name: "rotterdam", label: "Rotterdam", count: 21, overlap: 0 },
  ],
  species: [
    {
      name: "Mammalia",
      label: "Mammals",
      count: 142,
      overlap: 0,
      children: [
        {
          name: "Homo sapiens",
          label: "Human",
          count: 98,
          overlap: 0,
          children: [],
        },
        {
          name: "Mus musculus",
          label: "Mouse",
          count: 44,
          overlap: 0,
          children: [],
        },
      ],
    },
    {
      name: "Aves",
      label: "Birds",
      count: 27,
      overlap: 0,
      children: [
        {
          name: "Gallus gallus",
          label: "Chicken",
          count: 27,
          overlap: 0,
          children: [],
        },
      ],
    },
  ],
  available: [
    { name: "true", label: "Yes", count: 113, overlap: 0 },
    { name: "false", label: "No", count: 56, overlap: 0 },
    { name: "_null_", label: "Not set", count: 9, overlap: 0 },
  ],
  status: [
    { name: "active", label: "Active", count: 89, overlap: 0 },
    { name: "archived", label: "Archived", count: 52, overlap: 0 },
    { name: "pending", label: "Pending", count: 28, overlap: 0 },
  ],
};

const nestedColumnMetaRef = ref(
  new Map([
    [
      "owner.city",
      {
        labelParts: ["Owner", "City"],
        columnType: "ONTOLOGY",
        refTableId: "Cities",
        refSchemaId: null as string | null,
      },
    ],
  ])
);

const filterStatesRef = ref<Map<string, IFilterValue>>(
  new Map<string, IFilterValue>([
    ["owner.city", { operator: "equals", value: ["amsterdam"] }],
    ["name", { operator: "like", value: ["dog", "cat"] }],
    [
      "age",
      {
        operator: "between",
        value: [
          [10, 20],
          [30, 40],
        ],
      },
    ],
    ["available", { operator: "equals", value: ["false", "_null_"] }],
  ])
);
const searchValueRef = ref("");
const visibleFilterIdsRef = ref<string[]>([
  "owner.city",
  "species",
  "available",
  "status",
  "age",
  "name",
]);
const columnsRef = ref<ColumnMetadata[]>(columns);

const gqlFilter = computed<IGraphQLFilter>(() =>
  buildGraphQLFilter(filterStatesRef.value, columns, searchValueRef.value)
);

const activeFilters = computed<ActiveFilter[]>(() => {
  const result: ActiveFilter[] = [];
  for (const [columnId, filterValue] of filterStatesRef.value) {
    const column = columns.find((col) => col.id === columnId);
    const nestedMeta = nestedColumnMetaRef.value.get(columnId);
    const labelParts = nestedMeta?.labelParts ?? [
      column?.label ?? column?.id ?? columnId,
    ];
    const effectiveColumn =
      column ?? ({ id: columnId, columnType: "STRING" } as ColumnMetadata);
    const optionLabels = buildLabelMap(effectiveColumn, null);
    const { displayValue, values } = formatFilterValue(
      filterValue,
      optionLabels
    );
    if (displayValue) {
      result.push({ columnId, labelParts, displayValue, values });
    }
  }
  return result;
});

function setFilter(columnId: string, value: IFilterValue | null) {
  const next = new Map(filterStatesRef.value);
  if (value === null) {
    next.delete(columnId);
  } else {
    next.set(columnId, value);
  }
  filterStatesRef.value = next;
}

function removeFilter(columnId: string) {
  setFilter(columnId, null);
}

function clearFilters() {
  filterStatesRef.value = new Map();
  searchValueRef.value = "";
}

function toggleFilter(columnId: string) {
  if (visibleFilterIdsRef.value.includes(columnId)) {
    visibleFilterIdsRef.value = visibleFilterIdsRef.value.filter(
      (id) => id !== columnId
    );
    removeFilter(columnId);
  } else {
    visibleFilterIdsRef.value = [columnId, ...visibleFilterIdsRef.value];
  }
}

function resetFilters() {
  clearFilters();
  visibleFilterIdsRef.value = [
    "owner.city",
    "species",
    "available",
    "status",
    "age",
    "name",
  ];
}

function getCountedOptions(columnId: string) {
  return computed<CountedOption[]>(() => mockCounts[columnId] ?? []);
}

function isCountLoading(columnId: string) {
  return computed(() => false);
}

const collapsedRef = ref(new Set<string>());
const showCountError = ref(false);

const visibleColumns = computed<ColumnMetadata[]>(() =>
  visibleFilterIdsRef.value.map((id) => {
    const flat = columnsRef.value.find((col) => col.id === id);
    if (flat) return flat;
    const nested = nestedColumnMetaRef.value.get(id);
    return {
      id,
      name: id,
      label: nested?.labelParts?.join(" / ") ?? id,
      columnType: (nested?.columnType ??
        "STRING") as ColumnMetadata["columnType"],
      table: "Samples",
      position: 0,
    } as ColumnMetadata;
  })
);

const mockFilters: UseFilters = {
  filterStates: filterStatesRef,
  searchValue: searchValueRef,
  gqlFilter,
  activeFilters,
  setFilter,
  setSearch: (val: string) => {
    searchValueRef.value = val;
  },
  clearFilters,
  removeFilter,
  columns: columnsRef,
  visibleFilterIds: visibleFilterIdsRef,
  visibleColumns,
  toggleFilter,
  resetFilters,
  getCountedOptions,
  isCountLoading,
  isSaturated: (_columnId: string) => computed(() => false),
  hasCountError: (columnId: string) =>
    computed(() => showCountError.value && columnId === "species"),
  nestedColumnMeta: nestedColumnMetaRef,
  registerNestedColumn: () => {},
  schemaId: ref("demo"),
  tableId: ref("Samples"),
  toggleCollapse: (id: string) => {
    const next = new Set(collapsedRef.value);
    if (next.has(id)) {
      next.delete(id);
    } else {
      next.add(id);
    }
    collapsedRef.value = next;
  },
  isCollapsed: (id: string) => collapsedRef.value.has(id),
};
</script>
