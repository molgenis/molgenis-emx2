<script setup lang="ts">
import { computed } from "vue";
import type { Count } from "../../../types/variableGrid";

const props = withDefaults(
  defineProps<{
    count?: Count;
    loading: boolean;
    selected: boolean;
    label: string;
    threshold?: number;
    selectionStyle?: "checkbox" | "cell";
  }>(),
  { selectionStyle: "checkbox" }
);
const emit = defineEmits<{ toggle: [] }>();

const hasData = computed(() => !!props.count && props.count.kind !== "noData");
function onSpace() {
  if (hasData.value) emit("toggle");
}
</script>

<template>
  <td
    role="gridcell"
    tabindex="-1"
    :aria-selected="hasData ? selected : undefined"
    class="border border-theme px-2 py-1 text-center text-table-row focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current"
    :class="{
      'bg-hover': selected && selectionStyle === 'checkbox',
      'bg-button-primary text-button-primary font-bold':
        selected && selectionStyle === 'cell',
      'cursor-pointer hover:bg-hover':
        hasData && selectionStyle === 'cell' && !selected,
    }"
    @click="selectionStyle === 'cell' && onSpace()"
    @keydown.space.self.prevent="onSpace"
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
      <span v-if="selectionStyle === 'cell'" class="sr-only">{{ label }}</span>
      <InputCheckbox
        v-if="selectionStyle === 'checkbox'"
        tabindex="-1"
        :aria-label="label"
        :model-value="selected"
        @update:model-value="$emit('toggle')"
      />
      <template v-if="count.kind === 'count'">{{ count.n }}</template>
      <template v-else-if="threshold !== undefined">
        <span aria-hidden="true">&lt;{{ threshold }}</span>
        <span class="sr-only">fewer than {{ threshold }}</span>
      </template>
      <template v-else>&lt;threshold</template>
    </span>
  </td>
</template>
