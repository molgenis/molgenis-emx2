<script setup lang="ts">
import { computed, onActivated } from "vue";
import { useAsyncData, useRuntimeConfig } from "#app";
import LoadingContent from "../../../../tailwind-components/app/components/LoadingContent.vue";
import SelectedVariables from "../../components/SelectedVariables.vue";
import { fetchSelectedSections } from "../../composables/fetchSelectedSections";
import { useSelection } from "../../composables/useSelection";

const schema = useRuntimeConfig().public.schema;
const selection = useSelection();
const variableCount = computed(() => Object.keys(selection.value).length);

const {
  data: sections,
  status,
  refresh,
} = useAsyncData(
  "selected-sections",
  () => fetchSelectedSections(schema, selection.value),
  { immediate: false }
);

// The page is kept alive, so load on each visit instead of on each change made in the catalogue
onActivated(() => refresh());
</script>

<template>
  <section
    class="p-5 rounded-t-base rounded-b-alt bg-content text-title-contrast shadow-primary"
    aria-labelledby="selection-title"
  >
    <h2
      id="selection-title"
      class="mb-5 uppercase font-display text-heading-3xl"
    >
      Selection
    </h2>
    <p v-if="variableCount === 0">
      No variables selected yet. Select them in the catalogue to see them here.
    </p>
    <LoadingContent
      v-else
      id="selected-variables"
      :status="status"
      loadingText="Loading selected variables"
      errorText="The selected variables could not be loaded. Reopen this tab to try again."
      :showSlotOnError="false"
    >
      <p class="mb-5">
        <strong>{{ variableCount }}</strong>
        {{ variableCount === 1 ? "variable" : "variables" }} selected
      </p>
      <SelectedVariables :sections="sections ?? []" />
    </LoadingContent>
  </section>
</template>
