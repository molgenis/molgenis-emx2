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
  parent?: { name: string; label?: string; size: number; collapsed: boolean };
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
  () =>
    props.parent?.label ??
    props.parent?.name ??
    props.variable?.label ??
    props.variable?.name ??
    ""
);
const display = computed(() =>
  props.variable?.label
    ? `${props.variable.label} (${props.variable.name})`
    : title.value
);
const subtitle = computed(() =>
  props.parent
    ? props.parent.label
      ? props.parent.name
      : undefined
    : props.variable?.label
    ? props.variable.name
    : undefined
);
const subvariablesLabel = computed(() =>
  props.parent
    ? `${props.parent.size} ${
        props.parent.size === 1 ? "subvariable" : "subvariables"
      }`
    : ""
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
function cellTitle(event: string, state: string | undefined) {
  if (!cellHasData(event)) return undefined;
  const name = props.variable?.name ?? props.parent?.name;
  const action =
    state === "1"
      ? `Remove ${name} at ${event} from the cart`
      : `Add ${name} at ${event} to the cart`;
  const exact = exactText(event);
  return exact ? `${action} (${exact} participants)` : action;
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
  parentClick: [];
  toggleParent: [];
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
      :aria-expanded="parent ? !parent.collapsed : undefined"
      class="sticky left-[var(--grid-sticky-left,0px)] [translate:var(--grid-shift,0px)] z-10 w-64 min-w-64 max-w-64 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:pointer-events-none shadow-[inset_-1px_0_0_var(--border-color-theme)] bg-table group-hover:bg-hover px-2 py-0 text-left font-normal lg:w-72 lg:min-w-72 lg:max-w-72"
      :class="focusRing"
      @keydown.enter.shift.self.prevent="
        parent ? emit('parentClick') : emit('variableClick', variable!)
      "
      @keydown.enter.exact.self.prevent="
        parent ? emit('toggleParent') : emit('variableClick', variable!)
      "
      @keydown.space.exact.self.prevent="emit('toggleRow')"
    >
      <span
        v-if="variable?.parentVariable && depth > 0"
        aria-hidden="true"
        class="pointer-events-none absolute inset-y-0 border-l"
        :style="{ left: `calc(0.5rem + ${depth * 1.25 - 0.6}rem)` }"
      ></span>
      <span
        class="flex max-h-14 items-center gap-2 overflow-hidden"
        :style="{ paddingLeft: `${depth * 1.25}rem` }"
      >
        <InputCheckbox
          size="small"
          tabindex="-1"
          :aria-label="
            parent
              ? `Select ${title} and its subvariables`
              : `Select ${display}`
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
            class="max-w-full text-left leading-5 text-link hover:underline"
            @click="
              parent ? emit('parentClick') : emit('variableClick', variable!)
            "
          >
            <span class="block truncate" :title="title">{{ title }}</span>
          </button>
          <span
            v-if="subtitle"
            class="max-w-full truncate font-mono text-body-sm leading-4 text-table-row opacity-70"
            :title="subtitle"
            >{{ subtitle }}</span
          >
        </span>
        <span class="flex shrink-0 flex-col items-end self-start">
          <span class="flex h-5 items-center">
            <Button
              type="link"
              size="tiny"
              icon="info"
              :iconOnly="true"
              tabindex="-1"
              class="shrink-0"
              :label="`Details of ${title}`"
              tooltip=""
              @click="
                parent ? emit('parentClick') : emit('variableClick', variable!)
              "
            />
          </span>
          <button
            v-if="parent"
            type="button"
            tabindex="-1"
            class="flex h-4 items-center whitespace-nowrap p-0 text-body-sm leading-4 text-link hover:underline"
            :aria-expanded="!parent.collapsed"
            :aria-label="`${
              parent.collapsed ? 'Show' : 'Hide'
            } ${subvariablesLabel} of ${title}`"
            :title="subvariablesLabel"
            @click="emit('toggleParent')"
          >
            {{ parent.size }}
            <BaseIcon
              :name="parent.collapsed ? 'caret-down' : 'caret-up'"
              :width="16"
              aria-hidden="true"
            />
          </button>
        </span>
      </span>
    </th>
    <template v-for="(event, col) in events" :key="event">
      <td
        role="gridcell"
        tabindex="-1"
        :data-row="rowIndex"
        :data-col="col + 1"
        :title="cellTitle(event, mask[col])"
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
