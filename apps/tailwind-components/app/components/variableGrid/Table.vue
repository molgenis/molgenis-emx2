<script setup lang="ts">
import { computed, nextTick, ref } from "vue";
import type {
  Count,
  ICountResult,
  IGridCollectionEvent,
  IGridFilters,
  IGridVariable,
  IGridView,
  ITopic,
  SelectionScope,
} from "../../../types/variableGrid";
import { cellKey, refOf, variableKey } from "../../utils/variableGrid/cellKey";
import {
  cellsInScope,
  checkState,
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

const props = defineProps<{
  variables: IGridVariable[];
  topics: ITopic[];
  collectionEvents: IGridCollectionEvent[];
  filters: IGridFilters;
  counts?: ICountResult;
}>();
const selection = defineModel<ReadonlySet<string>>({ required: true });
const emit = defineEmits<{ variableClick: [variable: IGridVariable] }>();

const NO_COUNTS: ICountResult = {
  total: { kind: "belowThreshold" },
  cells: new Map(),
};
const NO_DATA: Count = { kind: "noData" };
const focusRing =
  "focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current";

const collapsedTopics = ref<ReadonlySet<string>>(new Set());
const collapsedSets = ref<ReadonlySet<string>>(new Set());
const activeRow = ref(0);
const activeCol = ref(0);
const gridEl = ref<HTMLElement | null>(null);

const loading = computed(() => props.counts === undefined);
const filtered = computed(() => ({ ...props.filters, counts: props.counts }));
const rows = computed(() => visibleRows(props.variables, filtered.value));
const events = computed(() =>
  visibleCollectionEvents(rows.value, filtered.value)
);
const view = computed<IGridView>(() => ({
  variables: props.variables,
  topics: props.topics,
  collectionEvents: props.filters.collectionEvents,
  visibleVariables: new Set(rows.value.map((v) => variableKey(refOf(v)))),
  visibleCollectionEvents: new Set(events.value),
  counts: props.counts ?? NO_COUNTS,
}));
const body = computed(() =>
  tableRows(
    rows.value,
    props.topics,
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
  return `Participants: ${total.kind === "count" ? total.n : "<threshold"}`;
});

function box(scope: SelectionScope) {
  return {
    state: checkState(selection.value, scope, view.value),
    disabled: cellsInScope(scope, view.value).length === 0,
  };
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
const stopRow = computed(() => Math.min(activeRow.value, body.value.length));
const stopCol = computed(() =>
  Math.min(activeCol.value, rowLength(stopRow.value) - 1)
);
function tabindex(row: number, col: number) {
  return row === stopRow.value && col === stopCol.value ? 0 : -1;
}

function positionOf(target: EventTarget | null) {
  const cell = (target as HTMLElement | null)?.closest<HTMLElement>(
    "[data-row]"
  );
  return cell
    ? { row: Number(cell.dataset.row), col: Number(cell.dataset.col) }
    : undefined;
}
function onFocusin(event: FocusEvent) {
  const position = positionOf(event.target);
  if (position) {
    activeRow.value = position.row;
    activeCol.value = position.col;
  }
}
async function onKeydown(event: KeyboardEvent) {
  const from = positionOf(event.target);
  if (!from) return;
  const lastRow = body.value.length;
  let { row, col } = from;
  switch (event.key) {
    case "ArrowRight":
      col += 1;
      break;
    case "ArrowLeft":
      col -= 1;
      break;
    case "ArrowDown":
      row += 1;
      break;
    case "ArrowUp":
      row -= 1;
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
  col = Math.max(0, Math.min(col, rowLength(row) - 1));
  activeRow.value = row;
  activeCol.value = col;
  await nextTick();
  gridEl.value
    ?.querySelector<HTMLElement>(`[data-row="${row}"][data-col="${col}"]`)
    ?.focus();
}
</script>

<template>
  <div>
    <p class="mb-2 flex gap-4 text-title-contrast" role="status">
      <span>{{ foundMessage }}</span>
      <span>{{ totalMessage }}</span>
    </p>
    <p v-if="emptyMessage" class="p-4 text-title-contrast">
      {{ emptyMessage }}
    </p>
    <div v-else class="max-h-[70vh] overflow-auto border border-theme">
      <table
        ref="gridEl"
        role="grid"
        aria-label="Variables by collection event"
        :aria-busy="loading"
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
              :tabindex="tabindex(0, 0)"
              class="sticky left-0 top-0 z-20 border border-theme bg-table px-2 py-1 text-left text-table-column-header"
              :class="focusRing"
              @keydown.space.self.prevent="toggle({ kind: 'all' })"
            >
              <span class="inline-flex items-center gap-2">
                <VariableGridTableScopeBox
                  label="Select all"
                  v-bind="box({ kind: 'all' })"
                  @toggle="toggle({ kind: 'all' })"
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
              :tabindex="tabindex(0, index + 1)"
              class="sticky top-0 z-10 border border-theme bg-table px-2 py-1 text-table-column-header"
              :class="focusRing"
              @keydown.space.self.prevent="
                toggle({ kind: 'column', collectionEvent: event })
              "
            >
              <span class="inline-flex flex-col items-center gap-2">
                <VariableGridTableScopeBox
                  :label="`Select ${event}`"
                  v-bind="box({ kind: 'column', collectionEvent: event })"
                  @toggle="toggle({ kind: 'column', collectionEvent: event })"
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
              :tabindex="tabindex(index + 1, 0)"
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
                <VariableGridTableScopeBox
                  :label="`Select topic ${row.topic}`"
                  v-bind="box({ kind: 'topic', topic: row.topic })"
                  @toggle="toggle({ kind: 'topic', topic: row.topic })"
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
              :tabindex="tabindex(index + 1, 0)"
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
                <VariableGridTableScopeBox
                  :label="`Select variable set ${row.set}`"
                  v-bind="box({ kind: 'set', set: row.set })"
                  @toggle="toggle({ kind: 'set', set: row.set })"
                />
              </span>
            </th>
            <template v-else>
              <th
                role="rowheader"
                scope="row"
                :data-row="index + 1"
                data-col="0"
                :tabindex="tabindex(index + 1, 0)"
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
                  <VariableGridTableScopeBox
                    :label="`Select ${row.variable.name}`"
                    v-bind="box({ kind: 'row', variable: refOf(row.variable) })"
                    @toggle="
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
                    <span v-if="row.variable.label" class="text-sm">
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
                :tabindex="tabindex(index + 1, col + 1)"
                :count="loading ? undefined : countOf(row.variable, event)"
                :loading="loading"
                :selected="
                  selection.has(
                    cellKey({
                      variable: refOf(row.variable),
                      collectionEvent: event,
                    })
                  )
                "
                :label="`${row.variable.name} at ${event}`"
                @toggle="toggleCell(row.variable, event)"
                @keydown.space.self.prevent="toggleCell(row.variable, event)"
              />
            </template>
          </tr>
        </tbody>
      </table>
    </div>
  </div>
</template>
