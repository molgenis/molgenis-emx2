<script setup lang="ts">
import { computed } from "vue";
import Checkbox from "../input/Checkbox.vue";
import InputSearch from "../input/Search.vue";

const props = defineProps<{
  id: string;
  found: number;
  collectionEventCount: number;
}>();

const search = defineModel<string>("search", { required: true });
const exact = defineModel<boolean>("exact", { required: true });

const message = computed(() => {
  if (props.collectionEventCount === 0) {
    return "Select at least one collection event to see variables.";
  }
  if (props.found === 0) {
    return "No variables found. Change the search, topic or filters.";
  }
  return props.found === 1
    ? "1 variable found"
    : `${props.found} variables found`;
});
</script>

<template>
  <div class="flex flex-col gap-2">
    <div class="flex items-center gap-4">
      <label :for="`${id}-search`" class="sr-only">Search variables</label>
      <InputSearch
        :id="`${id}-search`"
        v-model="search"
        placeholder="Search variables (from 3 characters)"
        class="grow"
      />
      <label
        v-if="search.trim() !== ''"
        class="flex shrink-0 cursor-pointer items-center gap-2 text-body-base text-title-contrast"
      >
        <Checkbox
          :modelValue="exact"
          @update:modelValue="exact = $event === true"
        />
        Exact match
      </label>
    </div>
    <p role="status" class="text-body-sm text-title-contrast">{{ message }}</p>
  </div>
</template>
