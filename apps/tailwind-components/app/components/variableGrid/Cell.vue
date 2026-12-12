<script setup lang="ts">
import type { Count } from "../../../types/variableGrid";

defineProps<{
  count?: Count;
  loading: boolean;
  selected: boolean;
  label: string;
}>();
defineEmits<{ toggle: [] }>();
</script>

<template>
  <td
    role="gridcell"
    class="border border-theme px-2 py-1 text-center text-table-row focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current"
    :class="{ 'bg-hover': selected }"
  >
    <span
      v-if="loading"
      class="block h-4 animate-pulse rounded-alt bg-disabled"
    >
      <span class="sr-only">Loading</span>
    </span>
    <span
      v-else-if="count && count.kind !== 'noData'"
      class="inline-flex items-center gap-2"
    >
      <InputCheckbox
        tabindex="-1"
        :aria-label="label"
        :model-value="selected"
        @update:model-value="$emit('toggle')"
      />
      {{ count.kind === "count" ? count.n : "<threshold" }}
    </span>
  </td>
</template>
