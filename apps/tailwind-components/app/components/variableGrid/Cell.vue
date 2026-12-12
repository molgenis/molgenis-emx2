<script setup lang="ts">
import { computed } from "vue";
import type { Count } from "../../../types/variableGrid";
import { formatNumber } from "../../utils/variableGrid/topicCounts";

const props = defineProps<{
  count?: Count;
  loading: boolean;
  selected: boolean;
  indeterminate?: boolean;
  label: string;
  threshold?: number;
}>();
const emit = defineEmits<{ toggle: [] }>();

const hasData = computed(() => !!props.count && props.count.kind !== "noData");
const ariaAttrs = computed<Record<string, unknown>>(() => ({
  "aria-selected": ariaSelected.value,
}));
const ariaSelected = computed(() => {
  if (!hasData.value) return undefined;
  return props.indeterminate ? "mixed" : props.selected ? "true" : "false";
});
function toggle() {
  if (hasData.value) emit("toggle");
}
</script>

<template>
  <td
    role="gridcell"
    tabindex="-1"
    v-bind="ariaAttrs"
    class="relative min-h-6 min-w-6 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none group-hover:bg-hover px-2 py-1 text-left text-table-row focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current"
    :class="{ 'cursor-pointer': hasData, 'bg-hover': selected }"
    @click="toggle"
    @keydown.space.exact.self.prevent="toggle"
  >
    <span
      v-if="loading"
      class="block h-4 animate-pulse rounded-alt bg-disabled"
    >
      <span class="sr-only">Loading</span>
    </span>
    <span
      v-else-if="!count || count.kind === 'noData'"
      class="flex items-center justify-start gap-2"
    >
      <span class="h-5 w-5 shrink-0" aria-hidden="true"></span>
      <span class="text-table-row opacity-40">
        <span aria-hidden="true">0</span>
        <span class="sr-only">{{ label }}: no data</span>
      </span>
    </span>
    <span v-else-if="count" class="flex items-center justify-start gap-2">
      <span class="sr-only">{{ label }}</span>
      <InputCheckbox
        aria-hidden="true"
        tabindex="-1"
        class="pointer-events-none"
        :model-value="selected"
        :indeterminate="indeterminate"
      />
      <template v-if="count.kind === 'count'">{{
        formatNumber(count.n)
      }}</template>
      <template v-else-if="threshold !== undefined">
        <span aria-hidden="true">&lt;{{ threshold }}</span>
        <span class="sr-only">fewer than {{ threshold }}</span>
      </template>
      <template v-else>&lt;threshold</template>
    </span>
  </td>
</template>
