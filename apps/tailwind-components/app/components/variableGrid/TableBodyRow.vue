<script setup lang="ts">
import type { Count, IGridVariable } from "../../../types/variableGrid";
import { ROW_HEIGHT } from "../../utils/variableGrid/gridWindow";

const NO_DATA: Count = { kind: "noData" };
const focusRing =
  "focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current";

defineProps<{
  variable: IGridVariable;
  depth: number;
  topicLabel?: string;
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
const emit = defineEmits<{
  variableClick: [variable: IGridVariable];
  toggleCell: [collectionEvent: string];
  toggleRow: [];
}>();
</script>

<template>
  <tr
    role="row"
    :aria-rowindex="rowIndex + 1"
    :style="{ height: `${ROW_HEIGHT}px` }"
  >
    <th
      role="rowheader"
      scope="row"
      :data-row="rowIndex"
      data-col="0"
      tabindex="-1"
      class="sticky left-[var(--grid-sticky-left,0px)] max-w-36 border border-theme bg-table px-2 py-0 text-left font-normal lg:max-w-none"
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
          :aria-label="`Select ${variable.name}`"
          :model-value="checked"
          :indeterminate="indeterminate"
          :disabled="disabled"
          @update:model-value="emit('toggleRow')"
        />
        <span class="flex min-w-0 flex-col items-start">
          <button
            type="button"
            tabindex="-1"
            class="max-w-full truncate text-link hover:underline"
            @click="emit('variableClick', variable)"
          >
            {{ variable.name }}
          </button>
          <span
            v-if="variable.label || topicLabel"
            class="max-w-full truncate text-body-sm"
          >
            {{ [variable.label, topicLabel].filter(Boolean).join(" · ") }}
          </span>
        </span>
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
      :label="`${variable.name} at ${event}`"
      @toggle="emit('toggleCell', event)"
    />
  </tr>
</template>
