<script setup lang="ts">
import { ref } from "vue";
import SearchBar from "../../components/variableGrid/SearchBar.vue";

const search = ref("");
const exact = ref(false);
</script>

<template>
  <SearchBar id="story-search" v-model:search="search" v-model:exact="exact" />
</template>
