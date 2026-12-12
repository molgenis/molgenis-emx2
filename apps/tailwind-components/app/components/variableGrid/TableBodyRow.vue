<script setup lang="ts">
import type { Count, IGridVariable } from "../../../types/variableGrid";

const NO_DATA: Count = { kind: "noData" };
const focusRing =
  "focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current";

const props = withDefaults(
  defineProps<{
    variable: IGridVariable;
    depth: number;
    rowIndex: number;
    events: string[];
    counts?: ReadonlyMap<string, Count>;
    pending: boolean;
    threshold?: number;
    selectionStyle?: "checkbox" | "cell";
    mask: string;
    checked: boolean;
    indeterminate: boolean;
    disabled: boolean;
  }>(),
  { selectionStyle: "checkbox" }
);
const emit = defineEmits<{
  variableClick: [variable: IGridVariable];
  toggleCell: [collectionEvent: string];
  toggleRow: [];
}>();
</script>

<template>
  <tr role="row" :aria-rowindex="rowIndex + 1">
    <th
      role="rowheader"
      scope="row"
      :data-row="rowIndex"
      data-col="0"
      tabindex="-1"
      class="sticky left-0 border border-theme bg-table px-2 py-1 text-left font-normal"
      :class="focusRing"
      @keydown.enter.self.prevent="emit('variableClick', variable)"
      @keydown.space.exact.self.prevent="emit('toggleRow')"
    >
      <span
        class="flex items-center gap-2"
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
        <span class="flex flex-col items-start">
          <button
            type="button"
            tabindex="-1"
            class="text-link hover:underline"
            @click="emit('variableClick', variable)"
          >
            {{ variable.name }}
          </button>
          <span v-if="variable.label" class="text-body-sm">
            {{ variable.label }}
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
      :threshold="props.threshold"
      :selection-style="selectionStyle"
      :selected="mask[col] === '1'"
      :label="`${variable.name} at ${event}`"
      @toggle="emit('toggleCell', event)"
    />
  </tr>
</template>
