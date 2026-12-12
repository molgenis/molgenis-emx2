<script setup lang="ts">
import { computed } from "vue";
import type { Count, IGridVariable } from "../../../types/variableGrid";
import { ROW_HEIGHT } from "../../utils/variableGrid/gridWindow";

const NO_DATA: Count = { kind: "noData" };
const focusRing =
  "focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current";

const props = defineProps<{
  variable: IGridVariable;
  depth: number;
  rowIndex: number;
  events: string[];
  counts?: ReadonlyMap<string, Count>;
  pending: boolean;
  threshold?: number;
  mask: string;
  checked: boolean;
  indeterminate: boolean;
  disabled: boolean;
}>();
const display = computed(() =>
  props.variable.label
    ? `${props.variable.label} (${props.variable.name})`
    : props.variable.name
);
const emit = defineEmits<{
  variableClick: [variable: IGridVariable];
  toggleCell: [collectionEvent: string];
  toggleRow: [];
}>();
</script>

<template>
  <tr
    role="row"
    class="group"
    :aria-rowindex="rowIndex + 1"
    :style="{ height: `${ROW_HEIGHT}px` }"
  >
    <th
      role="rowheader"
      scope="row"
      :data-row="rowIndex"
      data-col="0"
      tabindex="-1"
      class="sticky left-[var(--grid-sticky-left,0px)] [translate:var(--grid-shift,0px)] w-48 min-w-48 max-w-48 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none shadow-[inset_-1px_0_0_var(--border-color-theme)] bg-table group-hover:bg-hover px-2 py-0 text-left font-normal lg:w-64 lg:min-w-64 lg:max-w-64"
      :class="focusRing"
      @keydown.enter.self.prevent="emit('variableClick', variable)"
      @keydown.space.exact.self.prevent="emit('toggleRow')"
    >
      <span
        class="flex max-h-12 items-center gap-2 overflow-hidden"
        :style="{ paddingLeft: `${depth * 1.25}rem` }"
      >
        <InputCheckbox
          tabindex="-1"
          :aria-label="`Select ${display}`"
          :model-value="checked"
          :indeterminate="indeterminate"
          :disabled="disabled"
          @update:model-value="emit('toggleRow')"
        />
        <span class="flex min-w-0 grow flex-col items-start">
          <button
            type="button"
            tabindex="-1"
            class="line-clamp-2 max-w-full text-left text-body-sm leading-4 text-link hover:underline"
            @click="emit('variableClick', variable)"
          >
            {{ variable.label || variable.name }}
          </button>
          <span
            v-if="variable.label"
            class="max-w-full truncate font-mono text-body-xs leading-4 text-table-row opacity-70"
          >
            {{ variable.name }}
          </span>
        </span>
        <button
          type="button"
          tabindex="-1"
          class="flex h-6 w-6 shrink-0 items-center justify-center text-button-icon hover:text-button-icon-hover"
          :aria-label="`Details of ${variable.label || variable.name}`"
          @click="emit('variableClick', variable)"
        >
          <BaseIcon name="info" :width="18" aria-hidden="true" />
        </button>
      </span>
    </th>
    <VariableGridCell
      v-for="(event, col) in events"
      :key="event"
      :data-row="rowIndex"
      :data-col="col + 1"
      :count="pending ? undefined : counts?.get(event) ?? NO_DATA"
      :loading="pending"
      :threshold="threshold"
      :selected="mask[col] === '1'"
      :label="`${display} at ${event}`"
      @toggle="emit('toggleCell', event)"
    />
  </tr>
</template>
