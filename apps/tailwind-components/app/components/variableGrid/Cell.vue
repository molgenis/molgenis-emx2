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
function toggle() {
  if (hasData.value) emit("toggle");
}
</script>

<template>
  <td
    role="gridcell"
    tabindex="-1"
    :aria-selected="hasData ? selected : undefined"
    class="min-h-6 min-w-6 border border-theme px-2 py-1 text-center text-table-row focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current"
    :class="{ 'cursor-pointer': hasData }"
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
      v-else-if="count && count.kind !== 'noData'"
      class="flex items-center justify-center gap-2"
      :class="{
        'rounded-alt border border-current px-2 py-1':
          selectionStyle === 'cell',
        'bg-hover font-bold shadow-[inset_0_0_0_1px_currentColor]':
          selectionStyle === 'cell' && selected,
        'hover:bg-hover': selectionStyle === 'cell' && !selected,
        'bg-hover': selectionStyle === 'checkbox' && selected,
      }"
    >
      <span class="sr-only">{{ label }}</span>
      <InputCheckbox
        v-if="selectionStyle === 'checkbox'"
        aria-hidden="true"
        tabindex="-1"
        class="pointer-events-none"
        :model-value="selected"
      />
      <BaseIcon
        v-else-if="selected"
        name="check"
        :width="16"
        aria-hidden="true"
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
