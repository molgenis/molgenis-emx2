<script setup lang="ts">
import {
  computed,
  onBeforeUnmount,
  onMounted,
  onUpdated,
  ref,
  useId,
  watch,
} from "vue";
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
  toggleKeys,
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
const wrapEl = ref<HTMLElement | null>(null);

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
function scopeId(scope: SelectionScope): string {
  return scope.kind === "row"
    ? `row:${variableKey(scope.variable)}`
    : JSON.stringify(scope);
}
function keysOf(scope: SelectionScope): string[] {
  const id = scopeId(scope);
  let keys = scopeKeys.value.get(id);
  if (!keys) {
    keys = cellsInScope(scope, view.value).map(cellKey);
    scopeKeys.value.set(id, keys);
  }
  return keys;
}
function box(scope: SelectionScope) {
  const keys = keysOf(scope);
  const state = stateOf(selection.value, keys);
  return {
    modelValue: state === "checked",
    indeterminate: state === "indeterminate",
    disabled: keys.length === 0,
  };
}
function toggle(scope: SelectionScope) {
  selection.value = toggleKeys(selection.value, keysOf(scope));
}
const variableKeys = new WeakMap<IGridVariable, string>();
function idOf(variable: IGridVariable): string {
  let id = variableKeys.get(variable);
  if (id === undefined) {
    id = variableKey(refOf(variable));
    variableKeys.set(variable, id);
  }
  return id;
}
function countsOf(variable: IGridVariable) {
  return props.counts?.cells.get(idOf(variable));
}
function maskOf(variable: IGridVariable): string {
  return events.value
    .map((e) => (selection.value.has(keyOf(variable, e)) ? "1" : "0"))
    .join("");
}
function rowBox(variable: IGridVariable) {
  const { modelValue, ...rest } = box({
    kind: "row",
    variable: refOf(variable),
  });
  return { ...rest, checked: modelValue };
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
let stickyObserver: ResizeObserver | undefined;
function syncStickyOffsets() {
  const head = gridEl.value?.querySelector<HTMLElement>("thead tr");
  const corner = gridEl.value?.querySelector<HTMLElement>("thead th");
  const wrap = wrapEl.value;
  if (!head || !corner || !wrap) return;
  wrap.style.setProperty("--grid-header-height", `${head.offsetHeight}px`);
  wrap.style.scrollPaddingTop = `${head.offsetHeight}px`;
  wrap.style.scrollPaddingLeft = `${corner.offsetWidth}px`;
}
watch(gridEl, (el) => {
  stickyObserver?.disconnect();
  if (!el || typeof ResizeObserver === "undefined") return;
  stickyObserver = new ResizeObserver(syncStickyOffsets);
  const head = el.querySelector("thead tr");
  const corner = el.querySelector("thead th");
  if (head) stickyObserver.observe(head);
  if (corner) stickyObserver.observe(corner);
});
onBeforeUnmount(() => stickyObserver?.disconnect());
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
function pageSize(cell: HTMLElement): number {
  const wrap = gridEl.value?.parentElement;
  const header = gridEl.value?.querySelector<HTMLElement>("thead tr");
  const rowHeight = cell.closest("tr")?.offsetHeight || 1;
  const room = (wrap?.clientHeight ?? 0) - (header?.offsetHeight ?? 0);
  return Math.max(1, Math.floor(room / rowHeight));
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
    case "PageDown":
      row += pageSize(from.cell);
      vertical = true;
      break;
    case "PageUp":
      row -= pageSize(from.cell);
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
  target.focus({ preventScroll: true });
  target.scrollIntoView?.({ block: "nearest", inline: "nearest" });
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
      <template v-if="selectionStyle === 'cell'">
        Click a count to select it.
      </template>
    </p>
    <div
      v-if="!emptyMessage"
      ref="wrapEl"
      class="max-h-[70vh] overflow-auto border border-theme"
    >
      <table
        ref="gridEl"
        role="grid"
        aria-multiselectable="true"
        :aria-rowcount="body.length + 1"
        aria-label="Variables by collection event"
        :aria-busy="busy"
        :aria-describedby="hintId"
        class="border-separate border-spacing-0 bg-table text-table-row"
        @keydown="onKeydown"
        @focusin="onFocusin"
      >
        <thead>
          <tr role="row" aria-rowindex="1">
            <th
              role="columnheader"
              data-row="0"
              data-col="0"
              tabindex="-1"
              class="sticky left-0 top-0 z-20 border border-theme bg-table px-2 py-1 text-left text-table-column-header"
              :class="focusRing"
              @keydown.space.exact.self.prevent="toggle({ kind: 'all' })"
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
              @keydown.space.exact.self.prevent="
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
          <template v-for="(row, index) in body" :key="rowKey(row)">
            <tr
              v-if="row.kind !== 'variable'"
              role="row"
              :aria-rowindex="index + 2"
            >
              <th
                v-if="row.kind === 'topic'"
                role="rowheader"
                scope="row"
                :colspan="events.length + 1"
                :data-row="index + 1"
                data-col="0"
                tabindex="-1"
                :aria-expanded="!row.collapsed"
                class="sticky z-[5] border border-theme bg-content px-2 py-1 text-left font-bold text-title-contrast"
                style="top: var(--grid-header-height, 0px)"
                :class="focusRing"
                @keydown.enter.self.prevent="toggleTopic(row.topic)"
                @keydown.space.exact.self.prevent="
                  toggle({ kind: 'topic', topic: row.topic })
                "
              >
                <span
                  class="sticky left-0 inline-flex items-center gap-2"
                  :style="indent(row.depth)"
                >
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
                class="sticky z-[5] border border-theme bg-content px-2 py-1 text-left text-title-contrast"
                style="top: var(--grid-header-height, 0px)"
                :class="focusRing"
                @keydown.enter.self.prevent="toggleSet(row.topic, row.set)"
                @keydown.space.exact.self.prevent="
                  toggle({ kind: 'set', set: row.set })
                "
              >
                <span
                  class="sticky left-0 inline-flex items-center gap-2"
                  :style="indent(row.depth)"
                >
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
            </tr>
            <VariableGridTableBodyRow
              v-else
              :variable="row.variable"
              :depth="row.depth"
              :row-index="index + 1"
              :events="events"
              :counts="countsOf(row.variable)"
              :pending="pending"
              :threshold="threshold"
              :selection-style="selectionStyle"
              :mask="maskOf(row.variable)"
              v-bind="rowBox(row.variable)"
              @variable-click="emit('variableClick', row.variable)"
              @toggle-cell="toggleCell(row.variable, $event)"
              @toggle-row="
                toggle({ kind: 'row', variable: refOf(row.variable) })
              "
            />
          </template>
        </tbody>
      </table>
    </div>
  </div>
</template>
