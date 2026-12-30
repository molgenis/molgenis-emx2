<script setup lang="ts">
import { ref, watch } from "vue";
import InputSearch from "../../../tailwind-components/app/components/input/Search.vue";

const SEARCH_DELAY = 300;

const search = defineModel<string>({ required: true });
const input = ref<string>(search.value);

watch(search, (value) => {
  if (value !== input.value.trim()) {
    input.value = value;
  }
});

watch(input, (value, _previous, onCleanup) => {
  const timeout = setTimeout(() => {
    search.value = value.trim();
  }, SEARCH_DELAY);
  onCleanup(() => clearTimeout(timeout));
});
</script>

<template>
  <div>
    <label for="variable-search" class="block mb-2.5 font-bold">
      Search variables
    </label>
    <InputSearch
      id="variable-search"
      v-model="input"
      size="small"
      placeholder="For example: smoking"
    />
    <p class="mt-2.5 text-body-sm">
      Searches in variables, subvariables, variants and definitions.
    </p>
  </div>
</template>
