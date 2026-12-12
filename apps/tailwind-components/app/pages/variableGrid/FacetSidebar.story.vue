<script setup lang="ts">
import { ref } from "vue";
import type { IFacetSelection, ITopic } from "../../../types/variableGrid";
import FacetSidebar from "../../components/variableGrid/FacetSidebar.vue";
import TopicTree from "../../components/variableGrid/TopicTree.vue";

const collapsed = ref(false);
const facets = ref<IFacetSelection>({ sex: [], subpopulations: [] });
const selectedEvents = ref(["1A", "2A", "3A"]);
const hideWithoutData = ref(true);
const selectedTopics = ref<string[]>([]);

const topics: ITopic[] = [
  {
    name: "Lifestyle",
    ontologyTermURI: "https://example.org/topics/lifestyle",
  },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Smoking", parent: { name: "Lifestyle" } },
  { name: "Body measures" },
];
</script>

<template>
  <div class="flex gap-6">
    <FacetSidebar
      id="story-facets"
      v-model:collapsed="collapsed"
      v-model:facets="facets"
      v-model:selectedEvents="selectedEvents"
      v-model:hideWithoutData="hideWithoutData"
      :sexOptions="[
        {
          name: 'female',
          label: 'Female',
          ontologyTermURI: 'https://example.org/terms/female',
        },
        { name: 'male', label: 'Male' },
      ]"
      :subpopulationOptions="[
        { name: 'DEEP' },
        { name: 'UGLI', ontologyTermURI: 'https://example.org/cohorts/ugli' },
      ]"
      :ageGroupOptions="[
        { name: '18-29' },
        { name: '30-39' },
        { name: '40-49' },
      ]"
      :ageGroupEvents="['1A', '2A']"
      :collectionEvents="[{ name: '1A' }, { name: '2A' }, { name: '3A' }]"
    >
      <TopicTree id="story-topics" v-model="selectedTopics" :topics="topics" />
    </FacetSidebar>
    <pre class="min-w-0 text-title-contrast">{{
      JSON.stringify(
        { facets, selectedEvents, hideWithoutData, selectedTopics },
        null,
        2
      )
    }}</pre>
  </div>
</template>
