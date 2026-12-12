<script setup lang="ts">
import { computed } from "vue";
import Button from "../Button.vue";
import type { Count, IGridVariable } from "../../../types/variableGrid";
import {
  ROW_HEIGHT,
  exactNumber,
  formatNumber,
} from "../../utils/variableGrid/rows";

const NO_DATA: Count = { kind: "noData" };
const focusRing =
  "focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current";

const props = defineProps<{
  variable?: IGridVariable;
  set?: { name: string; size: number; collapsed: boolean };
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
const title = computed(
  () => props.set?.name ?? props.variable?.label ?? props.variable?.name ?? ""
);
const display = computed(() =>
  props.variable?.label
    ? `${props.variable.label} (${props.variable.name})`
    : title.value
);
const subtitle = computed(() =>
  props.set
    ? `${props.set.size} ${props.set.size === 1 ? "variable" : "variables"}`
    : props.variable?.label
    ? props.variable.name
    : undefined
);
function countOf(event: string): Count {
  return props.counts?.get(event) ?? NO_DATA;
}
function countText(event: string) {
  const count = countOf(event);
  return count.kind === "count" ? formatNumber(count.n) : undefined;
}
function exactText(event: string) {
  const count = countOf(event);
  return count.kind === "count" && count.n >= 1000
    ? exactNumber(count.n)
    : undefined;
}
function cellHasData(event: string) {
  return !props.pending && countOf(event).kind !== "noData";
}
function selectedAttr(event: string, state?: string): Record<string, string> {
  if (!cellHasData(event)) return {};
  return {
    "aria-selected": state === "2" ? "mixed" : state === "1" ? "true" : "false",
  };
}
function toggleCell(event: string) {
  if (cellHasData(event)) emit("toggleCell", event);
}
const emit = defineEmits<{
  variableClick: [variable: IGridVariable];
  setClick: [];
  toggleSet: [];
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
      :aria-expanded="set ? !set.collapsed : undefined"
      class="sticky left-[var(--grid-sticky-left,0px)] [translate:var(--grid-shift,0px)] w-56 min-w-56 max-w-56 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:pointer-events-none shadow-[inset_-1px_0_0_var(--border-color-theme)] bg-table group-hover:bg-hover px-2 py-0 text-left font-normal lg:w-64 lg:min-w-64 lg:max-w-64"
      :class="focusRing"
      @keydown.enter.shift.self.prevent="
        set ? emit('setClick') : emit('variableClick', variable!)
      "
      @keydown.enter.exact.self.prevent="
        set ? emit('toggleSet') : emit('variableClick', variable!)
      "
      @keydown.space.exact.self.prevent="emit('toggleRow')"
    >
      <span
        class="flex max-h-14 items-center gap-2 overflow-hidden"
        :style="{ paddingLeft: `${depth * 1.25}rem` }"
      >
        <InputCheckbox
          size="small"
          tabindex="-1"
          :aria-label="
            set ? `Select variable set ${title}` : `Select ${display}`
          "
          :model-value="checked"
          :indeterminate="indeterminate"
          :disabled="disabled"
          @update:model-value="emit('toggleRow')"
        />
        <span class="flex min-w-0 grow flex-col items-start">
          <button
            type="button"
            tabindex="-1"
            class="flex max-w-full items-start gap-1 text-left leading-5 text-link hover:underline"
            :aria-expanded="set ? !set.collapsed : undefined"
            @click="set ? emit('toggleSet') : emit('variableClick', variable!)"
          >
            <BaseIcon
              v-if="set"
              :name="set.collapsed ? 'caret-right' : 'caret-down'"
              :width="16"
              aria-hidden="true"
              class="shrink-0"
            />
            <span class="line-clamp-2">{{ title }}</span>
          </button>
          <span
            v-if="subtitle"
            class="max-w-full truncate text-body-sm leading-4 text-table-row opacity-70"
            :class="{ 'font-mono': !set }"
          >
            {{ subtitle }}
          </span>
        </span>
        <Button
          type="link"
          size="tiny"
          icon="info"
          :iconOnly="true"
          tabindex="-1"
          class="shrink-0"
          :label="`Details of ${title}`"
          @click="set ? emit('setClick') : emit('variableClick', variable!)"
        />
      </span>
    </th>
    <template v-for="(event, col) in events" :key="event">
      <td
        role="gridcell"
        tabindex="-1"
        :data-row="rowIndex"
        :data-col="col + 1"
        :title="exactText(event)"
        v-bind="selectedAttr(event, mask[col])"
        class="relative min-h-6 min-w-6 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:pointer-events-none group-hover:bg-hover px-2 py-1 text-left text-table-row"
        :class="[
          focusRing,
          {
            'cursor-pointer': cellHasData(event),
            'bg-hover': mask[col] === '1',
          },
        ]"
        @click="toggleCell(event)"
        @keydown.space.exact.self.prevent="toggleCell(event)"
      >
        <span
          v-if="pending"
          class="block h-4 animate-pulse rounded-alt bg-disabled"
        >
          <span class="sr-only">Loading</span>
        </span>
        <span
          v-else-if="!cellHasData(event)"
          class="flex items-center justify-start gap-2"
        >
          <span class="h-4 w-4 shrink-0" aria-hidden="true"></span>
          <span class="text-table-row opacity-40">
            <span aria-hidden="true">0</span>
            <span class="sr-only">{{ display }} at {{ event }}: no data</span>
          </span>
        </span>
        <span v-else class="flex items-center justify-start gap-2">
          <span class="sr-only"
            >{{ display }} at {{ event
            }}<template v-if="exactText(event)"
              >: {{ exactText(event) }}</template
            ></span
          >
          <InputCheckbox
            size="small"
            aria-hidden="true"
            tabindex="-1"
            class="pointer-events-none"
            :model-value="mask[col] === '1'"
            :indeterminate="mask[col] === '2'"
          />
          <template v-if="countText(event)">{{ countText(event) }}</template>
          <template v-else-if="threshold !== undefined">
            <span aria-hidden="true">&lt;{{ threshold }}</span>
            <span class="sr-only">fewer than {{ threshold }}</span>
          </template>
          <template v-else>&lt;threshold</template>
        </span>
      </td>
    </template>
    <td
      aria-hidden="true"
      class="relative after:absolute after:inset-x-0 after:bottom-0 after:border-b after:pointer-events-none group-hover:bg-hover p-0"
    ></td>
  </tr>
</template>
