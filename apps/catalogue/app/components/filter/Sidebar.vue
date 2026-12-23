<script setup lang="ts">
import type {
  IFilter,
  IFilterCondition,
  IConditionsFilter,
  IOntologyRespItem,
} from "../../../interfaces/types";
const props = withDefaults(
  defineProps<{
    title: string;
    filters: IFilter[];
    mobileDisplay?: boolean;
    /** The options show their number of results in this table, options without results are hidden */
    countedTable: CountedTable;
  }>(),
  {
    mobileDisplay: false,
  }
);
import { computed } from "vue";
import FilterFacet from "./Facet.vue";
import FilterContainer from "./Container.vue";
import FilterSearch from "../../../../tailwind-components/app/components/filter/Search.vue";
import { createFacetLoader } from "../../../../tailwind-components/app/utils/facetLoader";
import fetchGraphql from "../../../../tailwind-components/app/composables/fetchGraphql";
import { fetchOntology } from "../../composables/fetchOntology";
import {
  buildFacetRequest,
  withDescriptions,
  type CountedTable,
} from "../../utils/facetFilter";
import { isConditionFilter } from "../../utils/filterUtils";

const emit = defineEmits(["update:filters"]);

const loadFacet = createFacetLoader(fetchGraphql);

const describedLoaders = Object.fromEntries(
  props.filters.flatMap(({ id, config }) =>
    config.type === "REF_ARRAY" && config.describeOptions
      ? [[id, withDescriptions(loadFacet, config.describeOptions)]]
      : []
  )
);

const facetRequests = computed(() =>
  Object.fromEntries(
    props.filters
      .filter(isConditionFilter)
      .map((filter) => [
        filter.id,
        buildFacetRequest(props.filters, filter, props.countedTable),
      ])
  )
);

async function loadTerms(
  { config }: IConditionsFilter,
  names: string[]
): Promise<IOntologyRespItem[]> {
  if (config.type === "REF_ARRAY") {
    const options = (await config.describeOptions?.(names)) ?? [];
    return options.map(({ name, description }) => ({
      name,
      definition: description,
    }));
  }
  const response = await fetchOntology(config.ontologyTableId, {
    filter: { name: { equals: names } },
  });
  return response.data[config.ontologyTableId] ?? [];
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
        :conditions="(filter as IConditionsFilter).conditions ?? []"
        @update:conditions="(value: IFilterCondition[]) => {(filter as IConditionsFilter).conditions = value; handleFilerUpdate(filter)}"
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
          v-else
          :label="filter.config.label"
          :request="facetRequests[filter.id]!"
          :loadFacet="describedLoaders[filter.id] ?? loadFacet"
          :loadTerms="(names: string[]) => loadTerms(filter as IConditionsFilter, names)"
          :mobileDisplay="mobileDisplay"
          :modelValue="(filter as IConditionsFilter).conditions"
          @update:modelValue="(value: IFilterCondition[]) => {(filter as IConditionsFilter).conditions = value; handleFilerUpdate(filter)}"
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
