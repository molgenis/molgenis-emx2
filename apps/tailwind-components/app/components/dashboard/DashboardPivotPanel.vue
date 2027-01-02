<script setup lang="ts">
import { computed, ref, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type {
  IDashboardDimension,
  IDashboardPanel,
} from "../../../types/dashboard";
import {
  useDashboardLoad,
  watchDashboardLoad,
  type GroupByQuery,
  type IGroupByLogEntry,
} from "../../composables/useDashboardLoad";
import {
  canSelect,
  isPicked,
  labelsOf,
  type IAxisGroup,
  type PageCache,
} from "../../utils/dashboard/axis";
import type {
  GroupByFilter,
  ResolveDimension,
} from "../../utils/dashboard/filter";
import {
  cellKey,
  countTitle,
  formatCount,
  sumRoots,
  type IPivotColumn,
  type IPivotRow,
  type IPivotTotals,
} from "../../utils/dashboard/pivot";
import {
  atKey,
  loadPivot,
  type IPivotData,
} from "../../utils/dashboard/pivotLoad";
import { withoutColumn, withoutLevel } from "../../utils/dashboard/panel";
import { GROUP_BY_PAGE_SIZE } from "../../utils/dashboard/query";
import Button from "../Button.vue";
import Message from "../Message.vue";
import DashboardHiddenNote from "./DashboardHiddenNote.vue";
import DashboardWatermark from "./DashboardWatermark.vue";
import PivotTable from "./PivotTable.vue";

type PivotPanel = Extract<IDashboardPanel, { kind: "pivot" }>;

interface IDashboardPivotPanel {
  root: string;
  rootLabel?: string;
  panel: PivotPanel;
  filter?: GroupByFilter;
  query: GroupByQuery;
  resolve: ResolveDimension;
  dropEdge?: "rows" | "columns" | null;
  dropReady?: boolean;
}

const props = defineProps<IDashboardPivotPanel>();

const emit = defineEmits<{
  "update:panel": [panel: PivotPanel];
  labels: [part: "rows" | "columns", labels: Record<string, string>];
  log: [entries: IGroupByLogEntry[]];
}>();

const cache: PageCache = new Map();
const { data, error, loading, log, run } = useDashboardLoad<
  IPivotData & { levelLabels: string[]; columnLabel: string | null }
>(() => props.query);

watch(log, () => emit("log", log.value), { immediate: true });

const panelId = computed(() =>
  `dashboard-pivot-${props.panel.id}`.replace(/[^\w-]/g, "")
);

const title = ref("");
const shownTitle = computed(() =>
  props.panel.rows.length === 0 ? "Empty table" : title.value
);
const pages = ref<Record<string, number>>({});
const columnOffset = ref(0);
const closed = ref<string[]>([]);

const labelOf = (columns: IColumn[]) =>
  columns.map((column) => column.label ?? column.id).join(" › ");
const levelLabels = computed(() =>
  props.panel.rows.map((dimension) => labelOf(props.resolve(dimension)))
);

function load() {
  if (props.panel.rows.length === 0) return;
  const levelLabelsAtLoad = levelLabels.value;
  const columnLabelAtLoad = props.panel.columns
    ? labelOf(props.resolve(props.panel.columns))
    : null;
  return run(async (ask) => {
    const columns = props.panel.columns
      ? props.resolve(props.panel.columns)
      : undefined;
    title.value = countTitle(props.rootLabel ?? props.root, [
      ...levelLabels.value,
      ...(columns ? [labelOf(columns)] : []),
    ]);
    const loaded = await loadPivot(
      ask,
      {
        root: props.root,
        levels: props.panel.rows.map(props.resolve),
        columns,
        filter: props.filter,
        offsets: pages.value,
        columnOffset: columnOffset.value,
      },
      cache
    );
    return {
      ...loaded,
      levelLabels: levelLabelsAtLoad,
      columnLabel: columnLabelAtLoad,
    };
  });
}

watchDashboardLoad(
  () =>
    JSON.stringify([
      props.filter,
      props.root,
      props.panel.rows,
      props.panel.columns,
    ]),
  () => [pages.value, columnOffset.value],
  () => {
    cache.clear();
    pages.value = {};
    columnOffset.value = 0;
  },
  load
);

const topBlock = computed(() => data.value?.blocks.get(atKey([])));

const axes = computed(() => {
  const current = data.value;
  const top = topBlock.value;
  if (!current || !top) return [];
  return [
    { at: [], noun: "Rows", ...top.axis },
    ...(current.columns
      ? [{ at: undefined, noun: "Columns", ...current.columns }]
      : []),
  ];
});

watch(
  () => topBlock.value?.rows,
  (rows) => emit("labels", "rows", labelsOf(rows ?? [])),
  { immediate: true }
);
watch(
  () => data.value?.columns?.groups,
  (columns) => emit("labels", "columns", labelsOf(columns ?? [])),
  { immediate: true }
);

const zoomed = computed(() => ({
  rows: topBlock.value?.axis.whole ?? null,
  columns: data.value?.columns?.whole ?? null,
}));

const rowIndex = computed(() => {
  const index = new Map<string, { depth: number; row: IAxisGroup }>();
  const blocks = data.value?.blocks;
  const walk = (
    at: (string | null)[],
    depth: number,
    under = ""
  ): IPivotRow[] => {
    const block = blocks?.get(atKey(at));
    if (!block) return [];
    const columns = block.columns.filter(
      (column) => !column.hidden && !noneGroup(column)
    );
    const hiddenColumns = block.columns.filter(
      (column) => !column.hidden && noneGroup(column)
    );
    const control = (kind: "more" | "back", label: string): IPivotRow => ({
      key: JSON.stringify([at, null, kind]),
      label: `${label} under ${under}`,
      depth,
      selectable: false,
      selected: false,
      zoom: false,
      control: kind,
      open: null,
      cells: [],
      total: null,
    });
    const rows = block.rows
      .filter((row) => !row.hidden && !noneGroup(row))
      .flatMap((row) => {
        const key = JSON.stringify([at, row.key]);
        index.set(key, { depth, row });
        const below = row.kind === "rest" ? null : [...at, row.id];
        const hasBelow =
          below !== null && (blocks?.get(atKey(below))?.rows.length ?? 0) > 0;
        const open = hasBelow ? !closed.value.includes(key) : null;
        const hiddenNone =
          hiddenColumns.some(
            (column) => (block.cells.get(cellKey(row, column)) ?? 0) > 0
          ) ||
          (below !== null &&
            (blocks?.get(atKey(below))?.rows ?? []).some(
              (child) => noneGroup(child) && child.count > 0
            ));
        const rowTotal =
          zoomed.value.columns !== null
            ? sumRoots(block.cells, [row], columns)
            : row.count;
        const mine: IPivotRow = {
          key,
          label: row.label,
          ...(row.kind === "none" ? { empty: true } : {}),
          depth,
          selectable: depth === 0 && canSelect(row),
          selected: depth === 0 && isPicked(row, props.panel.selected.rows),
          zoom: row.kind === "rest",
          open,
          cells: columns.map((column) =>
            formatCount(block.cells.get(cellKey(row, column)))
          ),
          total: formatCount(rowTotal),
          ...(hiddenNone ? { hiddenNone } : {}),
        };
        return [
          mine,
          ...(below && open ? walk(below, depth + 1, row.label) : []),
        ];
      });
    return depth === 0
      ? rows
      : [
          ...rows,
          ...(block.axis.hasMore ? [control("more", "Show more")] : []),
          ...(block.axis.whole !== null
            ? [control("back", "Back to previous")]
            : []),
        ];
  };
  return { rows: walk([], 0), index };
});

const tableColumns = computed<IPivotColumn[]>(() =>
  (topBlock.value?.columns ?? [])
    .filter((column) => !column.hidden && !noneGroup(column))
    .map((column) => ({
      key: column.key,
      label: column.label,
      ...(column.kind === "none" ? { empty: true } : {}),
      selectable: data.value?.columns != null && canSelect(column),
      selected: isPicked(column, props.panel.selected.columns),
      zoom: column.kind === "rest",
    }))
);

const noneGroup = (group: { kind: string }) =>
  props.panel.hideNone === true && group.kind === "none";

const includesHidden = computed(
  () =>
    rowIndex.value.rows.some((row) => row.hiddenNone) ||
    totals.value?.totalHidden === true ||
    totals.value?.cellsHidden?.some(Boolean) === true
);

const totals = computed<IPivotTotals | null>(() => {
  const current = data.value;
  const top = topBlock.value;
  if (!current || !top) return null;
  const rows = top.rows.filter((row) => !row.hidden && !noneGroup(row));
  const columns = top.columns.filter(
    (column) => !column.hidden && !noneGroup(column)
  );
  const hiddenRows = top.rows.filter((row) => !row.hidden && noneGroup(row));
  const hiddenColumns = top.columns.filter(
    (column) => !column.hidden && noneGroup(column)
  );
  const { rows: zoomedRows, columns: zoomedColumns } = zoomed.value;
  const grand =
    zoomedRows !== null && zoomedColumns !== null
      ? sumRoots(top.cells, rows, columns)
      : zoomedRows ?? zoomedColumns ?? current.total;
  return {
    cells: columns.map((column) =>
      formatCount(
        zoomedRows !== null ? sumRoots(top.cells, rows, [column]) : column.count
      )
    ),
    cellsHidden: columns.map((column) =>
      hiddenRows.some((row) => (top.cells.get(cellKey(row, column)) ?? 0) > 0)
    ),
    totalHidden:
      hiddenRows.some((row) => row.count > 0) ||
      hiddenColumns.some((column) => column.count > 0),
    ...(current.columns ? { total: formatCount(grand) } : {}),
  };
});

function toggleSelected(axis: "rows" | "columns", id: string | null) {
  const list = props.panel.selected[axis];
  emit("update:panel", {
    ...props.panel,
    selected: {
      ...props.panel.selected,
      [axis]: list.includes(id)
        ? list.filter((entry) => entry !== id)
        : [...list, id],
    },
  });
}

function selectRow(key: string) {
  const found = rowIndex.value.index.get(key);
  if (found?.depth === 0 && found.row.kind !== "rest" && canSelect(found.row)) {
    toggleSelected("rows", found.row.id);
  }
}

function selectColumn(key: string) {
  const column = topBlock.value?.columns.find((entry) => entry.key === key);
  if (column && column.kind !== "rest" && canSelect(column)) {
    toggleSelected("columns", column.id);
  }
}

function step(by: number, at?: (string | null)[]) {
  if (loading.value) return;
  if (!at) {
    columnOffset.value = Math.max(0, columnOffset.value + by);
    return;
  }
  const key = atKey(at);
  pages.value = {
    ...pages.value,
    [key]: Math.max(0, (pages.value[key] ?? 0) + by),
  };
}

function pageRow(key: string, by: number) {
  const [at]: [(string | null)[]] = JSON.parse(key);
  step(by, at);
}

function toggleRow(key: string) {
  closed.value = closed.value.includes(key)
    ? closed.value.filter((entry) => entry !== key)
    : [...closed.value, key];
}

watch(
  () => JSON.stringify(props.panel.rows),
  () => {
    closed.value = [];
  }
);
</script>

<template>
  <section
    class="flex flex-col h-full border border-theme rounded-alt p-3 bg-content text-record-value"
    :aria-labelledby="`${panelId}-title`"
    :aria-busy="loading"
  >
    <header class="flex flex-wrap items-center gap-x-4 gap-y-1 mb-2 shrink-0">
      <h3
        :id="`${panelId}-title`"
        class="text-record-heading font-bold min-w-32 flex-1 break-words"
      >
        {{ shownTitle }}
      </h3>
      <slot name="actions" />
    </header>

    <div class="relative isolate min-h-0 flex-initial flex flex-col">
      <div
        class="relative min-h-0 flex-initial overflow-auto"
        role="region"
        tabindex="0"
        :aria-label="`${shownTitle}, content`"
      >
        <p
          v-if="panel.rows.length === 0"
          data-empty-table
          class="text-body-sm text-input-description"
        >
          This table has no fields. Drop a field here, or pick one from the
          fields list.
        </p>

        <div v-else-if="error" role="alert">
          <Message :id="`${panelId}-error`" invalid>{{ error }}</Message>
          <Button type="text" size="small" label="Try again" @click="load()" />
        </div>

        <template v-else-if="data">
          <div
            v-for="{ at, noun, whole } in axes.filter((a) => a.whole !== null)"
            :key="noun"
            class="flex items-center gap-4 mb-2"
          >
            <p>{{ noun }} within the other {{ whole }} of {{ data.total }}</p>
            <Button
              type="text"
              size="small"
              :label="`Back to previous ${noun.toLowerCase()}`"
              :disabled="loading"
              @click="step(-GROUP_BY_PAGE_SIZE, at)"
            />
          </div>
          <PivotTable
            :id="panelId"
            :caption="title"
            :levels="data.levelLabels"
            :columnLabel="data.columnLabel"
            :busy="loading"
            :columns="tableColumns"
            :rows="rowIndex.rows"
            :totals="totals"
            :overlaps="data.overlaps"
            :hideSubtotals="panel.hideSubtotals"
            :dropEdge="dropEdge"
            :dropReady="dropReady"
            @selectRow="selectRow"
            @selectColumn="selectColumn"
            @toggleRow="toggleRow"
            @zoomRow="pageRow($event, GROUP_BY_PAGE_SIZE)"
            @backRow="pageRow($event, -GROUP_BY_PAGE_SIZE)"
            @zoomColumn="step(GROUP_BY_PAGE_SIZE)"
            @removeLevel="emit('update:panel', withoutLevel(panel, $event))"
            @removeColumn="emit('update:panel', withoutColumn(panel))"
          />
          <div class="flex gap-4 mt-2">
            <template v-for="(axis, i) in axes" :key="i">
              <Button
                v-if="axis.hasMore"
                type="text"
                size="small"
                :label="`Show more ${axis.noun.toLowerCase()}`"
                :disabled="loading"
                @click="step(GROUP_BY_PAGE_SIZE, axis.at)"
              />
            </template>
          </div>
          <DashboardHiddenNote v-if="includesHidden" class="sticky left-0" />
          <div class="sticky left-0 h-10">
            <DashboardWatermark />
          </div>
        </template>
      </div>
    </div>
  </section>
</template>
