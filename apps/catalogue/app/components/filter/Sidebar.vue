<script setup lang="ts">
import type {
  IFilter,
  IFilterCondition,
  IOntologyFilter,
  IOntologyRespItem,
  IRefArrayFilter,
} from "../../../interfaces/types";
const props = withDefaults(
  defineProps<{
    title: string;
    filters: IFilter[];
    mobileDisplay?: boolean;
    /** Shows the number of results per ontology option, and hides the options without results */
    countedTable?: CountedTable;
  }>(),
  {
    mobileDisplay: false,
  }
);
import { computed } from "vue";
import FilterFacet from "./Facet.vue";
import FilterContainer from "./Container.vue";
import FilterSearch from "../../../../tailwind-components/app/components/filter/Search.vue";
import FilterOntology from "./Ontology.vue";
import FilterList from "./List.vue";
import { createFacetLoader } from "../../../../tailwind-components/app/utils/facetLoader";
import fetchGraphql from "../../../../tailwind-components/app/composables/fetchGraphql";
import { fetchOntology } from "../../composables/fetchOntology";
import { buildFacetRequest, type CountedTable } from "../../utils/facetFilter";

const emit = defineEmits(["update:filters"]);

const loadFacet = createFacetLoader(fetchGraphql);

const facetRequests = computed(() => {
  const countedTable = props.countedTable;
  if (!countedTable) return {};
  return Object.fromEntries(
    props.filters
      .filter((filter) => filter.config.type === "ONTOLOGY")
      .map((filter) => [
        filter.id,
        buildFacetRequest(
          props.filters,
          filter as IOntologyFilter,
          countedTable
        ),
      ])
  );
});

async function loadTerms(
  tableId: string,
  names: string[]
): Promise<IOntologyRespItem[]> {
  const response = await fetchOntology(tableId, {
    filter: { name: { equals: names } },
  });
  return response.data[tableId] ?? [];
}

function handleFilerUpdate(filter: IFilter) {
  const index = props.filters.findIndex((f: IFilter) => f.id === filter.id);
  const newFilters = [...props.filters];
  newFilters[index] = filter;
  emit("update:filters", newFilters);
}
</script>

<template>
  <div
    class="mt-7.5 rounded-t-base rounded-b-alt"
    :class="{ 'bg-sidebar-gradient': !mobileDisplay }"
  >
    <h2
      v-if="!mobileDisplay"
      class="p-5 uppercase font-display text-heading-3xl text-search-filter-title"
    >
      {{ title }}
    </h2>

    <template v-if="filters">
      <FilterContainer
        v-for="filter in filters"
        :title="filter.config.label"
        :conditions="(filter as IOntologyFilter | IRefArrayFilter).conditions ? (filter as IOntologyFilter | IRefArrayFilter).conditions : []"
        @update:conditions="(value: IFilterCondition[]) => {(filter as IOntologyFilter).conditions = value; handleFilerUpdate(filter)}"
        :search="filter.search"
        @update:search="
          (value: string | undefined) => {
            filter.search = value;
            handleFilerUpdate(filter);
          }
        "
        :mobileDisplay="mobileDisplay"
        :initialCollapsed="filter.config.initialCollapsed"
      >
        <FilterSearch
          v-if="filter.config.type === 'SEARCH'"
          :mobileDisplay="mobileDisplay"
          :model-value="filter.search || ''"
          @update:model-value="
            (value: string | undefined) => {
              filter.search = value;
              handleFilerUpdate(filter);
            }
          "
        />
        <FilterFacet
          v-else-if="
            filter.config.type === 'ONTOLOGY' && facetRequests[filter.id]
          "
          :label="filter.config.label"
          :request="facetRequests[filter.id]!"
          :loadFacet="loadFacet"
          :loadTerms="(names: string[]) => loadTerms((filter as IOntologyFilter).config.ontologyTableId, names)"
          :mobileDisplay="mobileDisplay"
          :modelValue="(filter as IOntologyFilter).conditions"
          @update:modelValue="(value: IFilterCondition[]) => {(filter as IOntologyFilter).conditions = value; handleFilerUpdate(filter)}"
        />
        <FilterOntology
          v-else-if="filter.config.type === 'ONTOLOGY'"
          :table-id="filter.config.ontologyTableId"
          :filter="filter.config.filter || {}"
          :mobileDisplay="mobileDisplay"
          :filterLabel="filter.config.label"
          :options="(filter as IOntologyFilter).options"
          :model-value="(filter as IOntologyFilter).conditions "
          @update:model-value="(value: IFilterCondition[]) => {(filter as IOntologyFilter).conditions = value; handleFilerUpdate(filter)}"
        />
        <FilterList
          v-else-if="filter.config.type === 'REF_ARRAY'"
          :table-id="filter.config.refTableId"
          :mobileDisplay="mobileDisplay"
          :name-field="filter.config.refFields?.name"
          :descriptionField="filter.config.refFields?.description"
          :options="(filter as IRefArrayFilter).options"
          :model-value="(filter as IRefArrayFilter).conditions"
          @update:model-value="(value: IFilterCondition[]) => {(filter as IRefArrayFilter).conditions = value; handleFilerUpdate(filter)}"
        />
      </FilterContainer>
    </template>

    <slot v-else></slot>

    <hr class="mx-5 border-black opacity-10" />

    <!-- <div class="flex items-center p-5">
      <button class="flex items-center">
        <BaseIcon name="plus" class="text-search-filter-action" :width="18" />
        <span
          class="ml-3 text-search-filter-action text-body-base hover:underline"
        >
          More filters
        </span>
      </button>
      <CustomTooltip
        label="More"
        hoverColor="white"
        content="tooltip"
        class="ml-3"
      />
    </div> -->
  </div>
</template>
