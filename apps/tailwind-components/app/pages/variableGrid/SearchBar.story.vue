<script setup lang="ts">
import { ref } from "vue";
import SearchBar from "../../components/variableGrid/SearchBar.vue";

const search = ref("");
const exact = ref(false);
</script>

<template>
  <div class="flex flex-col gap-8">
    <SearchBar
      id="story-search"
      v-model:search="search"
      v-model:exact="exact"
      :found="search.length >= 3 ? 12 : 240"
      :collectionEventCount="3"
    />
    <SearchBar
      id="story-search-empty"
      v-model:search="search"
      v-model:exact="exact"
      :found="0"
      :collectionEventCount="3"
    />
    <SearchBar
      id="story-search-no-event"
      v-model:search="search"
      v-model:exact="exact"
      :found="0"
      :collectionEventCount="0"
    />
  </div>
</template>
