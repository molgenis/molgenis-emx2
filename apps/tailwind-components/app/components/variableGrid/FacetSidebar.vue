<script setup lang="ts">
import { computed, ref } from "vue";
import type {
  IFacetOption,
  IFacetSelection,
  IGridCollectionEvent,
} from "../../../types/variableGrid";
import Checkbox from "../input/Checkbox.vue";
import Select from "../input/Select.vue";
import Sidebar from "../Sidebar.vue";
import FacetOptions from "./FacetOptions.vue";

const props = defineProps<{
  id: string;
  sexOptions: IFacetOption[];
  subpopulationOptions: IFacetOption[];
  ageGroupOptions: IFacetOption[];
  ageGroupEvents: string[];
  collectionEvents: IGridCollectionEvent[];
}>();

const collapsed = defineModel<boolean>("collapsed", { default: false });
const facets = defineModel<IFacetSelection>("facets", { required: true });
const selectedEvents = defineModel<string[]>("selectedEvents", {
  required: true,
});
const hideWithoutData = defineModel<boolean>("hideWithoutData", {
  required: true,
});

const ageAt = ref(facets.value.ageGroup?.at ?? props.ageGroupEvents[0] ?? "");

const eventOptions = computed<IFacetOption[]>(() =>
  props.collectionEvents.map((event) => ({ name: event.name }))
);

const activeFilterCount = computed(
  () =>
    facets.value.sex.length +
    facets.value.subpopulations.length +
    (facets.value.ageGroup?.groups.length ?? 0)
);

function setSex(sex: string[]) {
  facets.value = { ...facets.value, sex };
}

function setSubpopulations(subpopulations: string[]) {
  facets.value = { ...facets.value, subpopulations };
}

function setAgeGroups(groups: string[]) {
  facets.value = {
    ...facets.value,
    ageGroup: groups.length ? { groups, at: ageAt.value } : undefined,
  };
}

function setAgeAt(at: string) {
  ageAt.value = at;
  const { ageGroup } = facets.value;
  if (ageGroup)
    facets.value = { ...facets.value, ageGroup: { ...ageGroup, at } };
}
</script>

<template>
  <Sidebar v-model:collapsed="collapsed" :activeFilterCount="activeFilterCount">
    <div class="px-5 pb-3 pr-14 pt-3">
      <h2
        class="font-display text-heading-3xl font-bold uppercase text-search-filter-title"
      >
        Filters
      </h2>
    </div>

    <hr class="mx-5 border-t border-filter-divider" />
    <div class="flex flex-col gap-5 p-5">
      <FacetOptions
        legend="Sex"
        :options="sexOptions"
        :modelValue="facets.sex"
        @update:modelValue="setSex"
      />
      <FacetOptions
        legend="Subpopulation"
        :options="subpopulationOptions"
        :modelValue="facets.subpopulations"
        @update:modelValue="setSubpopulations"
      />
      <div>
        <FacetOptions
          legend="Age group"
          :options="ageGroupOptions"
          :modelValue="facets.ageGroup?.groups ?? []"
          @update:modelValue="setAgeGroups"
        />
        <label
          :for="`${id}-age-group-at`"
          class="mt-3 block text-body-sm text-search-filter-group-title"
        >
          Age at collection event
        </label>
        <Select
          :id="`${id}-age-group-at`"
          :options="ageGroupEvents"
          :modelValue="ageAt"
          @update:modelValue="setAgeAt(String($event))"
        />
      </div>
    </div>

    <hr class="mx-5 border-t border-filter-divider" />
    <div class="flex flex-col gap-4 p-5">
      <FacetOptions
        legend="Collection events"
        :options="eventOptions"
        v-model="selectedEvents"
      />
      <label
        class="flex cursor-pointer items-center gap-2 text-body-sm text-search-filter-group-title"
      >
        <Checkbox
          :modelValue="hideWithoutData"
          @update:modelValue="hideWithoutData = $event === true"
        />
        Hide variables without data
      </label>
    </div>

    <hr class="mx-5 border-t border-filter-divider" />
    <div class="p-5">
      <slot />
    </div>
  </Sidebar>
</template>
