<script setup lang="ts">
import { computed, onMounted, onUpdated, ref, useId } from "vue";
import type {
  Count,
  ICountResult,
  IGridFilters,
  IGridVariable,
  IGridView,
  SelectionScope,
} from "../../../types/variableGrid";
import { cellKey, refOf, variableKey } from "../../utils/variableGrid/cellKey";
import {
  cellsInScope,
  stateOf,
  toggleScope,
} from "../../utils/variableGrid/selection";
import {
  setCollapseKey,
  tableRows,
  type TableRow,
} from "../../utils/variableGrid/tableRows";
import {
  visibleCollectionEvents,
  visibleRows,
} from "../../utils/variableGrid/visibleRows";

const props = withDefaults(
  defineProps<{
    variables: IGridVariable[];
    filters: IGridFilters;
    counts?: ICountResult;
    loading?: boolean;
    threshold?: number;
    selectionStyle?: "checkbox" | "cell";
  }>(),
  { selectionStyle: "checkbox" }
);
const selection = defineModel<ReadonlySet<string>>({ required: true });
const emit = defineEmits<{ variableClick: [variable: IGridVariable] }>();

const NO_COUNTS: ICountResult = {
  total: { kind: "belowThreshold" },
  cells: new Map(),
};
const NO_DATA: Count = { kind: "noData" };
const focusRing =
  "focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current";
const hintId = useId();

const collapsedTopics = ref<ReadonlySet<string>>(new Set());
const collapsedSets = ref<ReadonlySet<string>>(new Set());
const gridEl = ref<HTMLElement | null>(null);

const pending = computed(() => props.counts === undefined);
const busy = computed(() => props.loading || pending.value);
const topics = computed(() => props.filters.topicTree);
const filtered = computed(() => ({ ...props.filters, counts: props.counts }));
const rows = computed(() => visibleRows(props.variables, filtered.value));
const events = computed(() =>
  visibleCollectionEvents(rows.value, filtered.value)
);
const view = computed<IGridView>(() => ({
  variables: props.variables,
  topics: topics.value,
  collectionEvents: props.filters.collectionEvents,
  visibleVariables: new Set(rows.value.map((v) => variableKey(refOf(v)))),
  visibleCollectionEvents: new Set(events.value),
  counts: props.counts ?? NO_COUNTS,
}));
const body = computed(() =>
  tableRows(
    rows.value,
    topics.value,
    collapsedTopics.value,
    collapsedSets.value
  )
);
const emptyMessage = computed(() => {
  if (props.filters.collectionEvents.length === 0) {
    return "Select at least one collection event.";
  }
  return rows.value.length === 0 ? "No variables found." : "";
});
const foundMessage = computed(
  () =>
    `${rows.value.length} ${
      rows.value.length === 1 ? "variable" : "variables"
    } found`
);
const totalMessage = computed(() => {
  const total = props.counts?.total;
  if (!total) return "Participants: loading";
  const below = `<${props.threshold ?? "threshold"}`;
  return `Participants: ${total.kind === "count" ? total.n : below}`;
});

const scopeKeys = computed(() => {
  void view.value;
  return new Map<string, string[]>();
});
function box(scope: SelectionScope) {
  const id = JSON.stringify(scope);
  let keys = scopeKeys.value.get(id);
  if (!keys) {
    keys = cellsInScope(scope, view.value).map(cellKey);
    scopeKeys.value.set(id, keys);
  }
  const state = stateOf(selection.value, keys);
  return {
    modelValue: state === "checked",
    indeterminate: state === "indeterminate",
    disabled: keys.length === 0,
  };
}
const cellKeys = new WeakMap<IGridVariable, Map<string, string>>();
function keyOf(variable: IGridVariable, collectionEvent: string): string {
  const perEvent = cellKeys.get(variable) ?? new Map<string, string>();
  cellKeys.set(variable, perEvent);
  let key = perEvent.get(collectionEvent);
  if (key === undefined) {
    key = cellKey({ variable: refOf(variable), collectionEvent });
    perEvent.set(collectionEvent, key);
  }
  return key;
}
function toggle(scope: SelectionScope) {
  selection.value = toggleScope(selection.value, scope, view.value);
}
function countOf(variable: IGridVariable, event: string): Count {
  return (
    props.counts?.cells.get(variableKey(refOf(variable)))?.get(event) ?? NO_DATA
  );
}
function toggleIn(set: ReadonlySet<string>, value: string): Set<string> {
  const next = new Set(set);
  if (!next.delete(value)) next.add(value);
  return next;
}
function toggleTopic(topic: string) {
  collapsedTopics.value = toggleIn(collapsedTopics.value, topic);
}
function toggleSet(topic: string | undefined, set: string) {
  collapsedSets.value = toggleIn(
    collapsedSets.value,
    setCollapseKey(topic, set)
  );
}
function toggleCell(variable: IGridVariable, collectionEvent: string) {
  toggle({
    kind: "cell",
    cell: { variable: refOf(variable), collectionEvent },
  });
}
function rowKey(row: TableRow): string {
  switch (row.kind) {
    case "topic":
      return JSON.stringify([row.kind, row.topic]);
    case "set":
      return JSON.stringify([row.kind, row.topic, row.set]);
    case "variable":
      return JSON.stringify([row.kind, row.topic, refOf(row.variable)]);
  }
}
function indent(depth: number) {
  return { paddingLeft: `${depth * 1.25}rem` };
}

function rowLength(row: number): number {
  const entry = body.value[row - 1];
  return row === 0 || entry?.kind === "variable" ? events.value.length + 1 : 1;
}
function cellAt(row: number, col: number) {
  return gridEl.value?.querySelector<HTMLElement>(
    `[data-row="${row}"][data-col="${col}"]`
  );
}
let stopRow = 0;
let stopCol = 0;
let wantedCol = 0;
let moving = false;
function setStop(cell: HTMLElement) {
  const old = gridEl.value?.querySelector<HTMLElement>('[tabindex="0"]');
  if (old !== cell) old?.setAttribute("tabindex", "-1");
  cell.setAttribute("tabindex", "0");
  stopRow = Number(cell.dataset.row);
  stopCol = Number(cell.dataset.col);
}
function ensureStop() {
  if (!gridEl.value || gridEl.value.querySelector('[tabindex="0"]')) return;
  const row = Math.min(stopRow, body.value.length);
  const cell =
    cellAt(row, Math.min(stopCol, rowLength(row) - 1)) ?? cellAt(0, 0);
  if (cell) setStop(cell);
}
onMounted(ensureStop);
onUpdated(ensureStop);

function positionOf(target: EventTarget | null) {
  const cell = (target as HTMLElement | null)?.closest<HTMLElement>(
    "[data-row]"
  );
  return cell
    ? { cell, row: Number(cell.dataset.row), col: Number(cell.dataset.col) }
    : undefined;
}
function onFocusin(event: FocusEvent) {
  const position = positionOf(event.target);
  if (!position) return;
  setStop(position.cell);
  if (!moving) wantedCol = position.col;
}
function onKeydown(event: KeyboardEvent) {
  const from = positionOf(event.target);
  if (!from) return;
  const lastRow = body.value.length;
  let { row, col } = from;
  let vertical = false;
  switch (event.key) {
    case "ArrowRight":
      col += 1;
      break;
    case "ArrowLeft":
      col -= 1;
      break;
    case "ArrowDown":
      row += 1;
      vertical = true;
      break;
    case "ArrowUp":
      row -= 1;
      vertical = true;
      break;
    case "Home":
      col = 0;
      if (event.ctrlKey) row = 0;
      break;
    case "End":
      col = rowLength(row) - 1;
      if (event.ctrlKey) {
        row = lastRow;
        col = rowLength(row) - 1;
      }
      break;
    default:
      return;
  }
  event.preventDefault();
  row = Math.max(0, Math.min(row, lastRow));
  col = Math.max(0, Math.min(vertical ? wantedCol : col, rowLength(row) - 1));
  if (!vertical) wantedCol = col;
  const target = cellAt(row, col);
  if (!target) return;
  setStop(target);
  moving = true;
  target.focus();
  moving = false;
}
</script>

<template>
  <div>
    <p class="mb-2 flex gap-4 text-title-contrast" role="status">
      <span>{{ foundMessage }}</span>
      <span>{{ totalMessage }}</span>
      <span v-if="loading">Updating counts</span>
    </p>
    <p v-if="emptyMessage" class="p-4 text-title-contrast">
      {{ emptyMessage }}
    </p>
    <p v-else :id="hintId" class="mb-2 text-body-sm text-title-contrast">
      Arrow keys move, Space selects, Enter opens or expands.
    </p>
    <div
      v-if="!emptyMessage"
      class="max-h-[70vh] overflow-auto border border-theme"
    >
      <table
        ref="gridEl"
        role="grid"
        aria-label="Variables by collection event"
        :aria-busy="busy"
        :aria-describedby="hintId"
        class="border-separate border-spacing-0 bg-table text-table-row"
        @keydown="onKeydown"
        @focusin="onFocusin"
      >
        <thead>
          <tr role="row">
            <th
              role="columnheader"
              data-row="0"
              data-col="0"
              tabindex="-1"
              class="sticky left-0 top-0 z-20 border border-theme bg-table px-2 py-1 text-left text-table-column-header"
              :class="focusRing"
              @keydown.space.self.prevent="toggle({ kind: 'all' })"
            >
              <span class="inline-flex items-center gap-2">
                <InputCheckbox
                  tabindex="-1"
                  aria-label="Select all"
                  v-bind="box({ kind: 'all' })"
                  @update:model-value="toggle({ kind: 'all' })"
                />
                Select all
              </span>
            </th>
            <th
              v-for="(event, index) in events"
              :key="event"
              role="columnheader"
              data-row="0"
              :data-col="index + 1"
              tabindex="-1"
              class="sticky top-0 z-10 border border-theme bg-table px-2 py-1 text-table-column-header"
              :class="focusRing"
              @keydown.space.self.prevent="
                toggle({ kind: 'column', collectionEvent: event })
              "
            >
              <span class="inline-flex flex-col items-center gap-2">
                <InputCheckbox
                  tabindex="-1"
                  :aria-label="`Select ${event}`"
                  v-bind="box({ kind: 'column', collectionEvent: event })"
                  @update:model-value="
                    toggle({ kind: 'column', collectionEvent: event })
                  "
                />
                <span
                  class="whitespace-nowrap [writing-mode:vertical-rl] rotate-180"
                >
                  {{ event }}
                </span>
              </span>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, index) in body" :key="rowKey(row)" role="row">
            <th
              v-if="row.kind === 'topic'"
              role="rowheader"
              scope="row"
              :colspan="events.length + 1"
              :data-row="index + 1"
              data-col="0"
              tabindex="-1"
              :aria-expanded="!row.collapsed"
              class="border border-theme bg-content px-2 py-1 text-left font-bold text-title-contrast"
              :class="focusRing"
              @keydown.enter.self.prevent="toggleTopic(row.topic)"
              @keydown.space.self.prevent="
                toggle({ kind: 'topic', topic: row.topic })
              "
            >
              <span class="flex items-center gap-2" :style="indent(row.depth)">
                <button
                  type="button"
                  tabindex="-1"
                  class="flex items-center gap-1 text-left"
                  :aria-expanded="!row.collapsed"
                  @click="toggleTopic(row.topic)"
                >
                  <BaseIcon
                    :name="row.collapsed ? 'caret-right' : 'caret-down'"
                    :width="16"
                    aria-hidden="true"
                  />
                  {{ row.topic }}
                </button>
                <InputCheckbox
                  tabindex="-1"
                  :aria-label="`Select topic ${row.topic}`"
                  v-bind="box({ kind: 'topic', topic: row.topic })"
                  @update:model-value="
                    toggle({ kind: 'topic', topic: row.topic })
                  "
                />
              </span>
            </th>
            <th
              v-else-if="row.kind === 'set'"
              role="rowheader"
              scope="row"
              :colspan="events.length + 1"
              :data-row="index + 1"
              data-col="0"
              tabindex="-1"
              :aria-expanded="!row.collapsed"
              class="border border-theme bg-content px-2 py-1 text-left text-title-contrast"
              :class="focusRing"
              @keydown.enter.self.prevent="toggleSet(row.topic, row.set)"
              @keydown.space.self.prevent="
                toggle({ kind: 'set', set: row.set })
              "
            >
              <span class="flex items-center gap-2" :style="indent(row.depth)">
                <button
                  type="button"
                  tabindex="-1"
                  class="flex items-center gap-1 text-left"
                  :aria-expanded="!row.collapsed"
                  @click="toggleSet(row.topic, row.set)"
                >
                  <BaseIcon
                    :name="row.collapsed ? 'caret-right' : 'caret-down'"
                    :width="16"
                    aria-hidden="true"
                  />
                  {{ row.set }}
                </button>
                <InputCheckbox
                  tabindex="-1"
                  :aria-label="`Select variable set ${row.set}`"
                  v-bind="box({ kind: 'set', set: row.set })"
                  @update:model-value="toggle({ kind: 'set', set: row.set })"
                />
              </span>
            </th>
            <template v-else>
              <th
                role="rowheader"
                scope="row"
                :data-row="index + 1"
                data-col="0"
                tabindex="-1"
                class="sticky left-0 border border-theme bg-table px-2 py-1 text-left font-normal"
                :class="focusRing"
                @keydown.enter.self.prevent="
                  emit('variableClick', row.variable)
                "
                @keydown.space.self.prevent="
                  toggle({ kind: 'row', variable: refOf(row.variable) })
                "
              >
                <span
                  class="flex items-center gap-2"
                  :style="indent(row.depth)"
                >
                  <InputCheckbox
                    tabindex="-1"
                    :aria-label="`Select ${row.variable.name}`"
                    v-bind="box({ kind: 'row', variable: refOf(row.variable) })"
                    @update:model-value="
                      toggle({ kind: 'row', variable: refOf(row.variable) })
                    "
                  />
                  <span class="flex flex-col items-start">
                    <button
                      type="button"
                      tabindex="-1"
                      class="text-link hover:underline"
                      @click="emit('variableClick', row.variable)"
                    >
                      {{ row.variable.name }}
                    </button>
                    <span v-if="row.variable.label" class="text-body-sm">
                      {{ row.variable.label }}
                    </span>
                  </span>
                </span>
              </th>
              <VariableGridCell
                v-for="(event, col) in events"
                :key="event"
                :data-row="index + 1"
                :data-col="col + 1"
                tabindex="-1"
                :count="pending ? undefined : countOf(row.variable, event)"
                :loading="pending"
                :threshold="threshold"
                :selection-style="selectionStyle"
                :selected="selection.has(keyOf(row.variable, event))"
                :label="`${row.variable.name} at ${event}`"
                @toggle="toggleCell(row.variable, event)"
              />
            </template>
          </tr>
        </tbody>
      </table>
    </div>
  </div>
</template>
