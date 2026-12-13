<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubeDimension, ICubePanel } from "../../../types/cube";
import { chooseChart, classifyPath } from "../../utils/cube/dimension";
import type { IDimensionNode } from "../../utils/cube/dimensionNodes";
import {
  andFilters,
  parentGroupFilters,
  type CubeFilter,
  type ICubeParent,
  type ResolveDimension,
} from "../../utils/cube/filter";
import {
  ALL_COLUMN,
  buildAxis,
  buildCellQuery,
  completeCells,
  cellKey,
  cubeRows,
  formatCell,
  nodePaths,
  readCells,
  tableLabel,
  withLevelCounts,
  type IAxisGroup,
  type ICell,
  type INodePath,
  type IPivotColumn,
  type IPivotRow,
  type IPivotTotals,
} from "../../utils/cube/pivot";
import {
  buildCubeQuery,
  buildTotalQuery,
  buildWithValueQuery,
  CUBE_PAGE_SIZE,
  pageGroupRows,
} from "../../utils/cube/query";
import DimensionTree from "./DimensionTree.vue";
import CubeQueryLog from "./CubeQueryLog.vue";
import Message from "../Message.vue";
import PivotTable from "./PivotTable.vue";

type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;
type Ask = (query: string) => Promise<unknown>;
type At = (string | null)[];

interface ICubePivotPanel {
  panel: PivotPanel;
  filter?: CubeFilter;
  query: (query: string, signal: AbortSignal) => Promise<unknown>;
  resolve: ResolveDimension;
  nodes: IDimensionNode[];
  rowOffset?: number;
  columnOffset?: number;
}

interface ILevel {
  at: At;
  rows: IAxisGroup[];
  columns: IAxisGroup[];
  cells: Map<string, ICell>;
  nodes: INodePath[];
}

interface IPivotData {
  total: number;
  rootLabel: string;
  hasColumns: boolean;
  overlaps: boolean;
  levels: Map<string, ILevel>;
}

const props = withDefaults(defineProps<ICubePivotPanel>(), {
  rowOffset: 0,
  columnOffset: 0,
});

const emit = defineEmits<{
  "update:panel": [panel: PivotPanel];
  expandNode: [path: string[]];
  "update:rowOffset": [offset: number];
  "update:columnOffset": [offset: number];
}>();

const data = ref<IPivotData | null>(null);
const log = ref<{ query: string; response: string }[]>([]);
const error = ref<string | null>(null);
const loading = ref(false);

const panelId = computed(() =>
  `cube-pivot-${props.panel.id}`.replace(/[^\w-]/g, "")
);
const rootTableId = computed(() => props.panel.rows.rootTableId);

const title = ref("");

let controller: AbortController | null = null;

const atKey = (at: At) => JSON.stringify(at);

function describeError(reason: unknown): string {
  return reason instanceof Error ? reason.message : String(reason);
}

function labelOf(columns: IColumn[]): string {
  return columns.map((column) => column.label ?? column.id).join(" > ");
}

function parentsOf(at: At, rowColumns: IColumn[]): ICubeParent[] | null {
  const parents: ICubeParent[] = [];
  for (let depth = 0; depth < at.length; depth++) {
    const prefix = at.slice(0, depth);
    const by = depth === 0 ? null : expansionAt(prefix)?.by;
    if (depth > 0 && !by) return null;
    parents.push({
      columns: by ? props.resolve(by) : rowColumns,
      id: at[depth] ?? null,
    });
  }
  return parents;
}

function expansionAt(at: At) {
  return props.panel.expanded.find((entry) => atKey(entry.at) === atKey(at));
}

async function loadPivot(ask: Ask): Promise<IPivotData> {
  const root = rootTableId.value;
  const rowColumns = props.resolve(props.panel.rows);
  const columnDimension = props.panel.columns;
  const columnColumns = columnDimension
    ? props.resolve(columnDimension)
    : undefined;
  const rootLabel = tableLabel(root);
  title.value = [
    labelOf(rowColumns),
    columnColumns ? `by ${labelOf(columnColumns)}` : "",
  ]
    .filter(Boolean)
    .join(" ");

  const countOf = async (query: string) =>
    cubeRows(await ask(query), root)[0]?._count ?? 0;

  async function loadAxis(
    columns: IColumn[],
    parents: ICubeParent[],
    total: number,
    offset = 0
  ): Promise<IAxisGroup[]> {
    const levelFilter = andFilters(
      props.filter,
      ...parentGroupFilters(parents)
    );
    const hasNone = chooseChart(columns) === "pie";
    const offsets = Array.from(
      { length: hasNone ? offset / CUBE_PAGE_SIZE + 1 : 1 },
      (_, page) => page * CUBE_PAGE_SIZE
    );
    const [answers, withValue] = await Promise.all([
      Promise.all(
        offsets.map((pageOffset) =>
          ask(
            buildCubeQuery(root, columns, {
              filter: props.filter,
              parents,
              offset: pageOffset,
            })
          )
        )
      ),
      hasNone ? countOf(buildWithValueQuery(root, columns, levelFilter)) : null,
    ]);
    const pages = answers.map((answer, page) =>
      pageGroupRows(cubeRows(answer, root), columns, offsets[page]!)
    );
    return buildAxis(columns, pages, total, withValue);
  }

  async function loadLevel(
    at: At,
    byColumns: IColumn[],
    parents: ICubeParent[],
    topColumns: IAxisGroup[],
    knownTotal?: number,
    offset = 0
  ): Promise<ILevel> {
    const levelFilter = andFilters(
      props.filter,
      ...parentGroupFilters(parents)
    );
    const total =
      knownTotal ?? (await countOf(buildTotalQuery(root, levelFilter)));
    const rows = await loadAxis(byColumns, parents, total, offset);
    const columns = rows.some((row) => row.kind === "rest")
      ? await levelColumns(topColumns, parents, total)
      : topColumns;
    const nodes = nodePaths(byColumns, columnColumns);
    const realRows = rows.filter((row) => row.kind !== "rest");
    const realColumns = columns.filter((column) => column.kind !== "rest");
    const known =
      realRows.length === 0 || realColumns.length === 0
        ? new Map<string, ICell>()
        : readCells(
            cubeRows(
              await ask(
                buildCellQuery(
                  root,
                  { columns: byColumns, shown: realRows.map((row) => row.id) },
                  columnColumns && {
                    columns: columnColumns,
                    shown: realColumns.map((column) => column.id),
                  },
                  { filter: props.filter, parents }
                )
              ),
              root
            ),
            byColumns,
            columnColumns,
            nodes
          );
    return {
      at,
      rows,
      columns,
      nodes,
      cells: completeCells(rows, columns, known),
    };
  }

  async function levelColumns(
    top: IAxisGroup[],
    parents: ICubeParent[],
    total: number
  ): Promise<IAxisGroup[]> {
    if (parents.length === 0) return top;
    if (!columnColumns) return [{ ...ALL_COLUMN, count: total }];
    const shown = top.filter((group) => group.kind !== "rest");
    const answer = await ask(
      buildCellQuery(
        root,
        undefined,
        { columns: columnColumns, shown: shown.map((group) => group.id) },
        { filter: props.filter, parents }
      )
    );
    return withLevelCounts(top, cubeRows(answer, root), columnColumns, total);
  }

  const total = await countOf(buildTotalQuery(root, props.filter));
  const columns = columnColumns
    ? await loadAxis(columnColumns, [], total, props.columnOffset)
    : [{ ...ALL_COLUMN, count: total }];
  const expansions = props.panel.expanded.flatMap((entry) => {
    const parents = parentsOf(entry.at, rowColumns);
    return parents ? [{ entry, parents }] : [];
  });
  const levels = await Promise.all([
    loadLevel([], rowColumns, [], columns, total, props.rowOffset),
    ...expansions.map(({ entry, parents }) =>
      loadLevel(entry.at, props.resolve(entry.by), parents, columns)
    ),
  ]);
  return {
    total,
    rootLabel,
    hasColumns: columnColumns !== undefined,
    overlaps:
      classifyPath(rowColumns) === "overlap" ||
      (columnColumns !== undefined &&
        classifyPath(columnColumns) === "overlap"),
    levels: new Map(levels.map((level) => [atKey(level.at), level])),
  };
}

async function load() {
  controller?.abort();
  const own = new AbortController();
  controller = own;
  loading.value = true;
  const entries: { query: string; response: string }[] = [];
  const ask: Ask = async (text) => {
    const entry = { query: text, response: "" };
    entries.push(entry);
    try {
      const result = await props.query(text, own.signal);
      entry.response = JSON.stringify(result, null, 2);
      return result;
    } catch (reason) {
      entry.response = describeError(reason);
      throw reason;
    }
  };
  try {
    const next = await loadPivot(ask);
    if (own.signal.aborted) return;
    data.value = next;
    error.value = null;
  } catch (reason) {
    if (own.signal.aborted) return;
    console.error("Cube pivot failed", reason);
    data.value = null;
    error.value = describeError(reason);
  } finally {
    if (!own.signal.aborted) {
      loading.value = false;
      log.value = entries;
    }
  }
}

watch(
  () =>
    JSON.stringify([
      props.filter,
      props.panel.rows,
      props.panel.columns,
      props.panel.expanded,
      props.rowOffset,
      props.columnOffset,
    ]),
  load,
  { immediate: true }
);

onBeforeUnmount(() => {
  controller?.abort();
});

const rowIndex = computed(() => {
  const index = new Map<string, { level: ILevel; row: IAxisGroup }>();
  const current = data.value;
  const walk = (level: ILevel | undefined, depth: number): IPivotRow[] => {
    if (!level || !current) return [];
    const { rootLabel } = current;
    const columns = level.columns.filter((column) => !column.hidden);
    return level.rows
      .filter((row) => !row.hidden)
      .flatMap((row) => {
        const key = JSON.stringify([level.at, row.key]);
        index.set(key, { level, row });
        const at = [...level.at, row.id];
        const open = row.kind !== "rest" && expansionAt(at) !== undefined;
        const mine: IPivotRow = {
          key,
          label: row.label,
          depth,
          selectable: depth === 0 && row.kind !== "rest",
          selected: depth === 0 && props.panel.selected.rows.includes(row.id),
          canExpand: row.kind !== "rest",
          zoom: depth === 0 && row.kind === "rest",
          expanded: open,
          cells: columns.map((column) =>
            formatCell(
              level.cells.get(cellKey(row, column)),
              rootLabel,
              level.nodes
            )
          ),
          total: formatCell({ root: row.count, parts: [] }, rootLabel, []),
        };
        return [
          mine,
          ...(open ? walk(current.levels.get(atKey(at)), depth + 1) : []),
        ];
      });
  };
  const rows = walk(current?.levels.get(atKey([])), 0);
  return { rows, index };
});

const topLevel = computed(() => data.value?.levels.get(atKey([])));

const tableColumns = computed<IPivotColumn[]>(() =>
  (topLevel.value?.columns ?? [])
    .filter((column) => !column.hidden)
    .map((column) => ({
      key: column.key,
      label: column.label,
      selectable: data.value?.hasColumns === true && column.kind !== "rest",
      selected: props.panel.selected.columns.includes(column.id),
      zoom: column.kind === "rest",
    }))
);

const totals = computed<IPivotTotals | null>(() => {
  const current = data.value;
  const top = topLevel.value;
  if (!current || !top || !current.hasColumns) return null;
  const root = (count: number) =>
    formatCell({ root: count, parts: [] }, current.rootLabel, []);
  return {
    cells: top.columns
      .filter((column) => !column.hidden)
      .map((column) => root(column.count)),
    total: root(current.total),
  };
});

function toggled<T>(list: T[], value: T): T[] {
  return list.includes(value)
    ? list.filter((entry) => entry !== value)
    : [...list, value];
}

function selectRow(key: string) {
  const found = rowIndex.value.index.get(key);
  if (!found || found.row.kind === "rest") return;
  emit("update:panel", {
    ...props.panel,
    selected: {
      ...props.panel.selected,
      rows: toggled(props.panel.selected.rows, found.row.id),
    },
  });
}

function selectColumn(key: string) {
  const column = topLevel.value?.columns.find((entry) => entry.key === key);
  if (!column || column.kind === "rest") return;
  emit("update:panel", {
    ...props.panel,
    selected: {
      ...props.panel.selected,
      columns: toggled(props.panel.selected.columns, column.id),
    },
  });
}

function zoomRows() {
  emit("update:rowOffset", props.rowOffset + CUBE_PAGE_SIZE);
}

function zoomColumns() {
  emit("update:columnOffset", props.columnOffset + CUBE_PAGE_SIZE);
}

function atOf(key: string): At | null {
  const found = rowIndex.value.index.get(key);
  return found ? [...found.level.at, found.row.id] : null;
}

function collapseRow(key: string) {
  const at = atOf(key);
  if (!at) return;
  const prefix = atKey(at).slice(0, -1);
  emit("update:panel", {
    ...props.panel,
    expanded: props.panel.expanded.filter(
      (entry) => !atKey(entry.at).startsWith(prefix)
    ),
  });
}

function pickDimension(key: string, path: string[]) {
  const at = atOf(key);
  if (!at) return;
  const by: ICubeDimension = { rootTableId: rootTableId.value, path };
  emit("update:panel", {
    ...props.panel,
    expanded: [
      ...props.panel.expanded.filter((entry) => atKey(entry.at) !== atKey(at)),
      { at, by },
    ],
  });
}
</script>

<template>
  <section
    class="border border-theme rounded-3px p-4 bg-content text-record-value"
    :aria-labelledby="`${panelId}-title`"
    :aria-busy="loading"
  >
    <header class="mb-2">
      <h3 :id="`${panelId}-title`" class="text-record-heading font-bold">
        {{ title }}
      </h3>
    </header>

    <div v-if="error" role="alert">
      <Message :id="`${panelId}-error`" invalid>{{ error }}</Message>
    </div>

    <template v-else-if="data">
      <p class="mb-2">Total: {{ data.total }}</p>
      <p v-if="data.overlaps" class="mb-2 text-sm">
        A record can be in more than one group, so the counts can add up to more
        than the total.
      </p>
      <div class="flex gap-4 mb-2">
        <button
          v-if="rowOffset > 0"
          type="button"
          class="text-link hover:underline focus-visible:underline"
          @click="
            emit('update:rowOffset', Math.max(0, rowOffset - CUBE_PAGE_SIZE))
          "
        >
          Back to previous rows
        </button>
        <button
          v-if="columnOffset > 0"
          type="button"
          class="text-link hover:underline focus-visible:underline"
          @click="
            emit(
              'update:columnOffset',
              Math.max(0, columnOffset - CUBE_PAGE_SIZE)
            )
          "
        >
          Back to previous columns
        </button>
      </div>
      <PivotTable
        :id="panelId"
        :caption="title"
        :rowHeader="data.rootLabel"
        :columns="tableColumns"
        :rows="rowIndex.rows"
        :totals="totals"
        @selectRow="selectRow"
        @selectColumn="selectColumn"
        @collapseRow="collapseRow"
        @zoomRow="zoomRows"
        @zoomColumn="zoomColumns"
      >
        <template #pick="{ rowKey, close }">
          <DimensionTree
            :nodes="nodes"
            @select="
              pickDimension(rowKey, $event);
              close();
            "
            @expand="emit('expandNode', $event)"
          />
        </template>
      </PivotTable>
    </template>

    <CubeQueryLog :id="panelId" :log="log" />
  </section>
</template>
