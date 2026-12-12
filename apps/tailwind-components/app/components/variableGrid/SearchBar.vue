<script setup lang="ts">
import Checkbox from "../input/Checkbox.vue";
import InputSearch from "../input/Search.vue";

defineProps<{ id: string }>();

const search = defineModel<string>("search", { required: true });
const exact = defineModel<boolean>("exact", { required: true });
</script>

<template>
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
</template>
