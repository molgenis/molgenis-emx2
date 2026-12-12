<script setup lang="ts">
import { ref } from "vue";
import type { ITopic } from "../../../types/variableGrid";
import { useFacetFilters } from "../../composables/useFacetFilters";
import { topicsToTreeNodes } from "../../utils/variableGrid/topicNodes";
import FilterSidebarContent from "../../components/filter/SidebarContent.vue";
import InfoLink from "../../components/InfoLink.vue";
import Checkbox from "../../components/input/Checkbox.vue";
import Select from "../../components/input/Select.vue";
import Tree from "../../components/input/Tree.vue";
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
const selectedTopics = ref<string[]>([]);

const topics: ITopic[] = [
  {
    name: "Lifestyle",
    definition: "How people live.",
    ontologyTermURI: "https://example.org/topics/lifestyle",
  },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Smoking", parent: { name: "Lifestyle" } },
  { name: "Body measures" },
];
const topicNodes = topicsToTreeNodes(topics);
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
          <InfoLink
            v-if="column.id === 'sex'"
            href="https://example.org/facets/sex"
            label="More about sex"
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
        <Tree
          id="story-topics"
          v-model="selectedTopics"
          :nodes="topicNodes"
          :emitSelectedChildren="false"
        />
      </div>
    </Sidebar>
    <pre class="min-w-0 text-title-contrast">{{
      JSON.stringify(
        { facets, selectedEvents, hideWithoutData, selectedTopics },
        null,
        2
      )
    }}</pre>
  </div>
</template>
