<script setup lang="ts">
import { ref } from "vue";
import { useFacetFilters } from "../../composables/useFacetFilters";
import FilterSidebarContent from "../../components/filter/SidebarContent.vue";
import Button from "../../components/Button.vue";
import Checkbox from "../../components/input/Checkbox.vue";
import Select from "../../components/input/Select.vue";
import Sidebar from "../../components/Sidebar.vue";

const { filters, columns, facets, selectedEvents, ageAt } = useFacetFilters({
  sex: [
    {
      name: "female",
      label: "Female",
      ontologyTermURI: "https://example.org/terms/female",
    },
    { name: "male", label: "Male" },
  ],
  subpopulations: [
    { name: "DEEP" },
    { name: "UGLI", ontologyTermURI: "https://example.org/cohorts/ugli" },
  ],
  ageGroups: [{ name: "18-29" }, { name: "30-39" }, { name: "40-49" }],
  collectionEvents: ["1A", "2A", "3A"],
  ageGroupEvents: ["1A", "2A"],
});

const collapsed = ref(false);
const hideWithoutData = ref(true);
</script>

<template>
  <div class="flex gap-6">
    <Sidebar v-model:collapsed="collapsed" :activeFilterCount="0">
      <FilterSidebarContent
        :filters="filters"
        :columns="columns"
        :customizable="false"
      >
        <template #column-title-suffix="{ column }">
          <Button
            v-if="column.id === 'sex'"
            type="inline"
            size="tiny"
            icon="info"
            :iconOnly="true"
            href="https://example.org/facets/sex"
            target="_blank"
            rel="noopener noreferrer"
            label="More about sex (opens in a new tab)"
          />
        </template>
        <template #column-extra="{ column }">
          <template v-if="column.id === 'ageGroup'">
            <label for="story-age-at" class="mt-3 block text-body-sm">
              Age at collection event
            </label>
            <Select id="story-age-at" v-model="ageAt" :options="['1A', '2A']" />
          </template>
        </template>
      </FilterSidebarContent>
      <div class="flex flex-col gap-4 p-5">
        <label class="flex cursor-pointer items-center gap-2 text-body-sm">
          <Checkbox
            :modelValue="hideWithoutData"
            @update:modelValue="hideWithoutData = $event === true"
          />
          Hide variables without data
        </label>
      </div>
    </Sidebar>
    <pre class="min-w-0 text-title-contrast">{{
      JSON.stringify({ facets, selectedEvents, hideWithoutData }, null, 2)
    }}</pre>
  </div>
</template>
