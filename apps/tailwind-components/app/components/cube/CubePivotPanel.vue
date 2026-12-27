<script setup lang="ts">
import { computed, ref, useTemplateRef, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubeDimension, ICubePanel } from "../../../types/cube";
import {
  useCubeLoad,
  watchCube,
  type CubeQuery,
} from "../../composables/useCubeLoad";
import {
  canSelect,
  hintOf,
  isPicked,
  labelsOf,
  type IAxisGroup,
  type PageCache,
} from "../../utils/cube/axis";
import { chooseChart } from "../../utils/cube/dimension";
import type { IDimensionPath } from "../../utils/cube/dimensionNodes";
import type { CubeFilter, ResolveDimension } from "../../utils/cube/filter";
import {
  cellKey,
  countTitle,
  formatCount,
  sumRoots,
  type HeaderTarget,
  type IPivotColumn,
  type IPivotRow,
  type IPivotTotals,
} from "../../utils/cube/pivot";
import { atKey, loadPivot, type IPivotData } from "../../utils/cube/pivotLoad";
import { CUBE_PAGE_SIZE } from "../../utils/cube/query";
import Button from "../Button.vue";
import CubeOrderSelect from "./CubeOrderSelect.vue";
import CubeQueryLog from "./CubeQueryLog.vue";
import Message from "../Message.vue";
import PivotTable from "./PivotTable.vue";

type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;

interface ICubePivotPanel {
  root: string;
  panel: PivotPanel;
  filter?: CubeFilter;
  query: CubeQuery;
  resolve: ResolveDimension;
  paths: IDimensionPath[];
}

const props = defineProps<ICubePivotPanel>();

const emit = defineEmits<{
  "update:panel": [panel: PivotPanel];
  labels: [part: "rows" | "columns", labels: Record<string, string>];
}>();

const cache: PageCache = new Map();
const { data, error, loading, log, run } = useCubeLoad<
  IPivotData & { levelLabels: string[]; columnLabel: string | null }
>(() => props.query);

const panelId = computed(() =>
  `cube-pivot-${props.panel.id}`.replace(/[^\w-]/g, "")
);

const title = ref("");
const pages = ref<Record<string, number>>({});
const notice = ref("");
const columnOffset = ref(0);
const closed = ref<string[]>([]);
const table = useTemplateRef<InstanceType<typeof PivotTable>>("table");

const labelOf = (columns: IColumn[]) =>
  columns.map((column) => column.label ?? column.id).join(" > ");
const levelLabels = computed(() =>
  props.panel.rows.map((dimension) => labelOf(props.resolve(dimension)))
);

function load() {
  const levelLabelsAtLoad = levelLabels.value;
  const columnLabelAtLoad = props.panel.columns
    ? labelOf(props.resolve(props.panel.columns))
    : null;
  return run(async (ask) => {
    const columns = props.panel.columns
      ? props.resolve(props.panel.columns)
      : undefined;
    title.value = countTitle(props.root, [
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
        order: props.panel.order,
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

watchCube(
  () =>
    JSON.stringify([
      props.filter,
      props.root,
      props.panel.rows,
      props.panel.columns,
      props.panel.order,
    ]),
  () => [pages.value, columnOffset.value],
  () => {
    cache.clear();
    pages.value = {};
    columnOffset.value = 0;
  },
  load
);

const ordersAxes = computed(() =>
  [
    ...props.panel.rows,
    ...(props.panel.columns ? [props.panel.columns] : []),
  ].some(
    (dimension) =>
      chooseChart(props.resolve(dimension), props.panel.order) !== "valueBars"
  )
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
    const columns = block.columns.filter((column) => !column.hidden);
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
      .filter((row) => !row.hidden)
      .flatMap((row) => {
        const key = JSON.stringify([at, row.key]);
        index.set(key, { depth, row });
        const below = row.kind === "rest" ? null : [...at, row.id];
        const hasBelow =
          below !== null && (blocks?.get(atKey(below))?.rows.length ?? 0) > 0;
        const open = hasBelow ? !closed.value.includes(key) : null;
        const rowTotal =
          zoomed.value.columns !== null
            ? sumRoots(block.cells, [row], columns)
            : row.count;
        const mine: IPivotRow = {
          key,
          label: row.label,
          hint: hintOf(row),
          depth,
          selectable: depth === 0 && canSelect(row),
          selected: depth === 0 && isPicked(row, props.panel.selected.rows),
          zoom: row.kind === "rest",
          open,
          cells: columns.map((column) =>
            formatCount(block.cells.get(cellKey(row, column)))
          ),
          total: formatCount(rowTotal),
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
    .filter((column) => !column.hidden)
    .map((column) => ({
      key: column.key,
      label: column.label,
      hint: hintOf(column),
      selectable: data.value?.columns != null && canSelect(column),
      selected: isPicked(column, props.panel.selected.columns),
      zoom: column.kind === "rest",
    }))
);

const totals = computed<IPivotTotals | null>(() => {
  const current = data.value;
  const top = topBlock.value;
  if (!current || !top) return null;
  const rows = top.rows.filter((row) => !row.hidden);
  const columns = top.columns.filter((column) => !column.hidden);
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

let focusAfter: HeaderTarget | null = null;

function setDimensions(
  change: { rows?: ICubeDimension[]; columns?: ICubeDimension },
  clear: { rows?: boolean; columns?: boolean },
  focus: HeaderTarget
) {
  const [first, ...rest] = change.rows ?? props.panel.rows;
  if (!first) return;
  focusAfter = focus;
  emit("update:panel", {
    ...props.panel,
    rows: [first, ...rest],
    columns: "columns" in change ? change.columns : props.panel.columns,
    selected: {
      rows: clear.rows ? [] : props.panel.selected.rows,
      columns: clear.columns ? [] : props.panel.selected.columns,
    },
  });
}

function isTaken(path: string[], except?: ICubeDimension) {
  const used = [...props.panel.rows, props.panel.columns].some(
    (dimension) =>
      dimension !== except && dimension?.path.join() === path.join()
  );
  notice.value = used
    ? `${path.join(" > ")} is already a row level or the column dimension.`
    : "";
  return used;
}

function pick(target: HeaderTarget, path: string[]) {
  if (loading.value) return;
  const { rows, columns } = props.panel;
  const held =
    target.kind === "level"
      ? rows[target.index]
      : target.kind === "column"
      ? columns
      : undefined;
  if (isTaken(path, held)) return table.value?.focusHeader(target);
  const dimension = { path };
  if (target.kind === "level") {
    const change = rows.map((row, i) => (i === target.index ? dimension : row));
    setDimensions({ rows: change }, { rows: target.index === 0 }, target);
  } else if (target.kind === "addLevel") {
    setDimensions(
      { rows: [...rows, dimension] },
      {},
      {
        kind: "level",
        index: rows.length,
      }
    );
  } else {
    setDimensions(
      { columns: dimension },
      { columns: target.kind === "column" },
      { kind: "column" }
    );
  }
}

function remove(target: Extract<HeaderTarget, { kind: "level" | "column" }>) {
  if (loading.value) return;
  const { rows } = props.panel;
  if (target.kind === "column") {
    setDimensions(
      { columns: undefined },
      { columns: true },
      {
        kind: "addColumn",
      }
    );
  } else {
    setDimensions(
      { rows: rows.filter((_, i) => i !== target.index) },
      { rows: target.index === 0 },
      { kind: "level", index: Math.min(target.index, rows.length - 2) }
    );
  }
}

watch(
  () => JSON.stringify(props.panel.rows),
  () => {
    closed.value = [];
    notice.value = "";
  }
);

watch(
  data,
  () => {
    if (focusAfter) table.value?.focusHeader(focusAfter);
    focusAfter = null;
  },
  { flush: "post" }
);
</script>

<template>
  <section
    class="flex flex-col h-full border border-theme rounded-3px p-3 bg-content text-record-value"
    :aria-labelledby="`${panelId}-title`"
    :aria-busy="loading"
  >
    <header class="flex flex-wrap items-center gap-x-4 gap-y-1 mb-2 shrink-0">
      <h3
        :id="`${panelId}-title`"
        class="text-record-heading font-bold min-w-32 flex-1 truncate"
        :title="title"
      >
        {{ title }}
      </h3>
      <CubeOrderSelect
        v-if="data && ordersAxes"
        :id="`${panelId}-order`"
        :modelValue="panel.order"
        @update:modelValue="emit('update:panel', { ...panel, order: $event })"
      />
      <slot name="actions" />
    </header>

    <div
      class="min-h-0 flex-1 overflow-auto"
      role="region"
      tabindex="0"
      :aria-label="`${title}, content`"
    >
      <div v-if="error" role="alert">
        <Message :id="`${panelId}-error`" invalid>{{ error }}</Message>
        <Button type="text" size="small" label="Try again" @click="load()" />
      </div>

      <template v-else-if="data">
        <p class="mb-2">Total: {{ data.total }}</p>
        <p v-if="data.overlaps" class="mb-2 text-sm">
          A record can be in more than one group, so the counts can add up to
          more than the total.
        </p>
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
            @click="step(-CUBE_PAGE_SIZE, at)"
          />
        </div>
        <div role="status">
          <Message
            v-if="notice"
            :id="`${panelId}-notice`"
            invalid
            class="mb-2"
            >{{ notice }}</Message
          >
        </div>
        <PivotTable
          ref="table"
          :id="panelId"
          :caption="title"
          :levels="data.levelLabels"
          :columnLabel="data.columnLabel"
          :paths="paths"
          :busy="loading"
          :columns="tableColumns"
          :rows="rowIndex.rows"
          :totals="totals"
          @selectRow="selectRow"
          @selectColumn="selectColumn"
          @toggleRow="toggleRow"
          @zoomRow="pageRow($event, CUBE_PAGE_SIZE)"
          @backRow="pageRow($event, -CUBE_PAGE_SIZE)"
          @zoomColumn="step(CUBE_PAGE_SIZE)"
          @pick="pick"
          @remove="remove"
        />
        <div class="flex gap-4 mt-2">
          <template v-for="(axis, i) in axes" :key="i">
            <Button
              v-if="axis.hasMore"
              type="text"
              size="small"
              :label="`Show more ${axis.noun.toLowerCase()}`"
              :disabled="loading"
              @click="step(CUBE_PAGE_SIZE, axis.at)"
            />
          </template>
        </div>
      </template>

      <CubeQueryLog :id="panelId" :log="log" />
    </div>
  </section>
</template>
