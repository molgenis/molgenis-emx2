<script setup lang="ts">
import { computed, ref, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubeDimension, ICubePanel } from "../../../types/cube";
import {
  useCubeLoad,
  watchCube,
  type CubeQuery,
} from "../../composables/useCubeLoad";
import {
  canSelect,
  cubeCount,
  cubeRows,
  hintOf,
  isPicked,
  isReal,
  labelsOf,
  planAxis,
  type IAxis,
  type IAxisGroup,
  type PageCache,
} from "../../utils/cube/axis";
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
  buildCellQuery,
  completeCells,
  cellKey,
  formatCell,
  nodePaths,
  readCells,
  sumRoots,
  tableLabel,
  withLevelCounts,
  type ICell,
  type INodePath,
  type IPivotColumn,
  type IPivotRow,
  type IPivotTotals,
} from "../../utils/cube/pivot";
import { buildTotalQuery, CUBE_PAGE_SIZE } from "../../utils/cube/query";
import Button from "../Button.vue";
import DimensionPicker from "./DimensionPicker.vue";
import CubeOrderSelect from "./CubeOrderSelect.vue";
import CubeQueryLog from "./CubeQueryLog.vue";
import Message from "../Message.vue";
import PivotTable from "./PivotTable.vue";

type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;
type At = (string | null)[];

interface ICubePivotPanel {
  panel: PivotPanel;
  filter?: CubeFilter;
  query: CubeQuery;
  resolve: ResolveDimension;
  nodes: IDimensionNode[];
}

interface ILevel {
  at: At;
  axis: IAxis;
  rows: IAxisGroup[];
  columns: IAxisGroup[];
  cells: Map<string, ICell>;
  nodes: INodePath[];
}

interface IPivotData {
  total: number;
  overlaps: boolean;
  columns: IAxis | null;
  levels: Map<string, ILevel>;
}

const props = defineProps<ICubePivotPanel>();

const emit = defineEmits<{
  "update:panel": [panel: PivotPanel];
  expandNode: [path: string[]];
  labels: [part: "rows" | "columns", labels: Record<string, string>];
}>();

const cache: PageCache = new Map();
const { data, error, loading, log, run } = useCubeLoad<IPivotData>(
  () => props.query
);

const panelId = computed(() =>
  `cube-pivot-${props.panel.id}`.replace(/[^\w-]/g, "")
);
const rootTableId = computed(() => props.panel.rows.rootTableId);
const rootLabel = computed(() => tableLabel(rootTableId.value));

const title = ref("");
const rowOffsets = ref<Record<string, number>>({});
const columnOffset = ref(0);
const TOP: At = [];

const atKey = (at: At) => JSON.stringify(at);
const under = (entry: At, at: At) => at.every((id, i) => entry[i] === id);

function labelOf(columns: IColumn[]): string {
  return columns.map((column) => column.label ?? column.id).join(" > ");
}

function parentsOf(at: At, rowColumns: IColumn[]): ICubeParent[] | null {
  const parents: ICubeParent[] = [];
  for (let depth = 0; depth < at.length; depth++) {
    const by = depth === 0 ? null : expansionAt(at.slice(0, depth))?.by;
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

function load() {
  return run(async (ask) => {
    const root = rootTableId.value;
    const filter = props.filter;
    const rowColumns = props.resolve(props.panel.rows);
    const columnColumns = props.panel.columns
      ? props.resolve(props.panel.columns)
      : undefined;
    title.value = [
      labelOf(rowColumns),
      columnColumns ? `by ${labelOf(columnColumns)}` : "",
    ]
      .filter(Boolean)
      .join(" ");

    const countOf = async (query: string) =>
      cubeCount((await ask({ total: query })).total, root);
    async function readAxis(
      columns: IColumn[],
      offset: number,
      parents: ICubeParent[] = []
    ) {
      const plan = planAxis(
        { root, columns, filter, parents, order: props.panel.order },
        offset,
        cache
      );
      return plan.read(await ask(plan.queries));
    }

    async function levelColumns(
      top: IAxisGroup[],
      parents: ICubeParent[]
    ): Promise<IAxisGroup[]> {
      if (parents.length === 0) return top;
      const total = await countOf(
        buildTotalQuery(
          root,
          andFilters(filter, ...parentGroupFilters(parents))
        )
      );
      if (!columnColumns) return [{ ...ALL_COLUMN, count: total }];
      const answer = await ask({
        columns: buildCellQuery(
          root,
          undefined,
          {
            columns: columnColumns,
            shown: top.filter(isReal).map((group) => group.id),
          },
          { filter, parents }
        ),
      });
      return withLevelCounts(
        top,
        cubeRows(answer.columns, root),
        columnColumns,
        total
      );
    }

    async function loadLevel(
      at: At,
      byColumns: IColumn[],
      parents: ICubeParent[],
      topColumns: IAxisGroup[],
      offset: number
    ): Promise<ILevel> {
      const axis = await readAxis(byColumns, offset, parents);
      const rows = axis.groups;
      const columns = rows.some((row) => row.kind === "rest")
        ? await levelColumns(topColumns, parents)
        : topColumns;
      const nodes = nodePaths(byColumns, columnColumns);
      const realRows = rows.filter(isReal);
      const realColumns = columns.filter(isReal);
      const known =
        realRows.length === 0 || realColumns.length === 0
          ? new Map<string, ICell>()
          : readCells(
              cubeRows(
                (
                  await ask({
                    cells: buildCellQuery(
                      root,
                      {
                        columns: byColumns,
                        shown: realRows.map((row) => row.id),
                      },
                      columnColumns && {
                        columns: columnColumns,
                        shown: realColumns.map((column) => column.id),
                      },
                      { filter, parents }
                    ),
                  })
                ).cells,
                root
              ),
              byColumns,
              columnColumns,
              nodes
            );
      return {
        at,
        axis,
        rows,
        columns,
        nodes,
        cells: completeCells(rows, columns, known),
      };
    }

    const [total, columnAxis] = await Promise.all([
      countOf(buildTotalQuery(root, filter)),
      columnColumns ? readAxis(columnColumns, columnOffset.value) : null,
    ]);
    const topColumns = columnAxis
      ? columnAxis.groups
      : [{ ...ALL_COLUMN, count: total }];
    const expansions = props.panel.expanded.flatMap((entry) => {
      const parents = parentsOf(entry.at, rowColumns);
      return parents ? [{ entry, parents }] : [];
    });
    const levels = await Promise.all([
      loadLevel(TOP, rowColumns, [], topColumns, offsetOf(TOP)),
      ...expansions.map(({ entry, parents }) =>
        loadLevel(
          entry.at,
          props.resolve(entry.by),
          parents,
          topColumns,
          offsetOf(entry.at)
        )
      ),
    ]);
    return {
      total,
      overlaps:
        classifyPath(rowColumns) === "overlap" ||
        (columnColumns !== undefined &&
          classifyPath(columnColumns) === "overlap"),
      columns: columnAxis,
      levels: new Map(levels.map((level) => [atKey(level.at), level])),
    };
  });
}

watchCube(
  () =>
    JSON.stringify([
      props.filter,
      props.panel.rows,
      props.panel.columns,
      props.panel.order,
    ]),
  () => [props.panel.expanded, rowOffsets.value, columnOffset.value],
  () => {
    cache.clear();
    rowOffsets.value = {};
    columnOffset.value = 0;
  },
  load
);

const ordersAxes = computed(() =>
  [
    props.panel.rows,
    ...(props.panel.columns ? [props.panel.columns] : []),
    ...props.panel.expanded.map((entry) => entry.by),
  ].some(
    (dimension) =>
      chooseChart(props.resolve(dimension), props.panel.order) !== "valueBars"
  )
);

const topLevel = computed(() => data.value?.levels.get(atKey(TOP)));

const axes = computed(() => [
  ...(topLevel.value
    ? [{ at: TOP, noun: "Rows", ...topLevel.value.axis }]
    : []),
  ...(data.value?.columns
    ? [{ at: undefined, noun: "Columns", ...data.value.columns }]
    : []),
]);

watch(
  () => topLevel.value?.rows,
  (rows) => emit("labels", "rows", labelsOf(rows ?? [])),
  { immediate: true }
);
watch(
  () => data.value?.columns?.groups,
  (columns) => emit("labels", "columns", labelsOf(columns ?? [])),
  { immediate: true }
);

const zoomed = computed(() => ({
  rows: topLevel.value?.axis.whole ?? null,
  columns: data.value?.columns?.whole ?? null,
}));

const rowIndex = computed(() => {
  const index = new Map<string, { level: ILevel; row: IAxisGroup }>();
  const controls = new Map<string, ILevel>();
  const current = data.value;
  const walk = (
    level: ILevel | undefined,
    depth: number,
    under?: string
  ): IPivotRow[] => {
    if (!level || !current) return [];
    const columns = level.columns.filter((column) => !column.hidden);
    const control = (kind: "more" | "back", label: string): IPivotRow => {
      const key = JSON.stringify([level.at, kind]);
      controls.set(key, level);
      return {
        key,
        label,
        depth,
        selectable: false,
        selected: false,
        canExpand: false,
        zoom: false,
        control: kind,
        under,
        expanded: false,
        cells: [],
        total: null,
      };
    };
    const rows = level.rows
      .filter((row) => !row.hidden)
      .flatMap((row) => {
        const key = JSON.stringify([level.at, row.key]);
        index.set(key, { level, row });
        const at = row.kind === "rest" ? null : [...level.at, row.id];
        const open = at !== null && expansionAt(at) !== undefined;
        const rowTotal =
          zoomed.value.columns !== null
            ? sumRoots(level.cells, [row], columns)
            : row.count;
        const mine: IPivotRow = {
          key,
          label: row.label,
          hint: hintOf(row),
          depth,
          selectable: depth === 0 && canSelect(row),
          selected: depth === 0 && isPicked(row, props.panel.selected.rows),
          canExpand: canSelect(row),
          zoom: row.kind === "rest",
          expanded: open,
          cells: columns.map((column) =>
            formatCell(
              level.cells.get(cellKey(row, column)),
              rootLabel.value,
              level.nodes
            )
          ),
          total: formatCell({ root: rowTotal, parts: [] }, rootLabel.value, []),
        };
        return [
          mine,
          ...(open && at
            ? walk(current.levels.get(atKey(at)), depth + 1, row.label)
            : []),
        ];
      });
    if (level.at.length === 0) return rows;
    return [
      ...rows,
      ...(level.axis.hasMore ? [control("more", "Show more")] : []),
      ...(level.axis.whole !== null
        ? [control("back", "Back to previous")]
        : []),
    ];
  };
  const rows = walk(topLevel.value, 0);
  return { rows, index, controls };
});

const tableColumns = computed<IPivotColumn[]>(() =>
  (topLevel.value?.columns ?? [])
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
  const top = topLevel.value;
  if (!current?.columns || !top) return null;
  const rows = top.rows.filter((row) => !row.hidden);
  const columns = top.columns.filter((column) => !column.hidden);
  const root = (count: number) =>
    formatCell({ root: count, parts: [] }, rootLabel.value, []);
  const { rows: zoomedRows, columns: zoomedColumns } = zoomed.value;
  const grand =
    zoomedRows !== null && zoomedColumns !== null
      ? sumRoots(top.cells, rows, columns)
      : zoomedRows ?? zoomedColumns ?? current.total;
  return {
    cells: columns.map((column) =>
      root(
        zoomedRows !== null ? sumRoots(top.cells, rows, [column]) : column.count
      )
    ),
    total: root(grand),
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
  const row = rowIndex.value.index.get(key)?.row;
  if (row && row.kind !== "rest" && canSelect(row)) {
    toggleSelected("rows", row.id);
  }
}

function selectColumn(key: string) {
  const column = topLevel.value?.columns.find((entry) => entry.key === key);
  if (column && column.kind !== "rest" && canSelect(column)) {
    toggleSelected("columns", column.id);
  }
}

const offsetOf = (at: At) => rowOffsets.value[atKey(at)] ?? 0;

function step(by: number, at?: At) {
  if (loading.value) return;
  if (at) {
    rowOffsets.value = {
      ...rowOffsets.value,
      [atKey(at)]: Math.max(0, offsetOf(at) + by),
    };
  } else {
    columnOffset.value = Math.max(0, columnOffset.value + by);
  }
}

function pageRow(key: string, by: number) {
  const level =
    rowIndex.value.controls.get(key) ?? rowIndex.value.index.get(key)?.level;
  if (level) step(by, level.at);
}

function atOf(key: string): At | null {
  const found = rowIndex.value.index.get(key);
  return found && found.row.kind !== "rest"
    ? [...found.level.at, found.row.id]
    : null;
}

function forgetOffsetsUnder(at: At) {
  rowOffsets.value = Object.fromEntries(
    Object.entries(rowOffsets.value).filter(
      ([key]) => !under(JSON.parse(key), at)
    )
  );
}

function collapseRow(key: string) {
  const at = atOf(key);
  if (!at) return;
  forgetOffsetsUnder(at);
  emit("update:panel", {
    ...props.panel,
    expanded: props.panel.expanded.filter((entry) => !under(entry.at, at)),
  });
}

function pickDimension(key: string, path: string[]) {
  const at = atOf(key);
  if (!at) return;
  const by: ICubeDimension = { rootTableId: rootTableId.value, path };
  forgetOffsetsUnder(at);
  emit("update:panel", {
    ...props.panel,
    expanded: [
      ...props.panel.expanded.filter((entry) => !under(entry.at, at)),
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
    <header class="flex flex-wrap items-center gap-x-4 gap-y-1 mb-2">
      <h3
        :id="`${panelId}-title`"
        class="text-record-heading font-bold mr-auto"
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

    <div v-if="error" role="alert">
      <Message :id="`${panelId}-error`" invalid>{{ error }}</Message>
      <button
        type="button"
        class="text-link hover:underline focus-visible:underline"
        @click="load()"
      >
        Try again
      </button>
    </div>

    <template v-else-if="data">
      <p class="mb-2">Total: {{ data.total }}</p>
      <p v-if="data.overlaps" class="mb-2 text-sm">
        A record can be in more than one group, so the counts can add up to more
        than the total.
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
      <PivotTable
        :id="panelId"
        :caption="title"
        :rowHeader="rootLabel"
        :columns="tableColumns"
        :rows="rowIndex.rows"
        :totals="totals"
        @selectRow="selectRow"
        @selectColumn="selectColumn"
        @collapseRow="collapseRow"
        @zoomRow="pageRow($event, CUBE_PAGE_SIZE)"
        @backRow="pageRow($event, -CUBE_PAGE_SIZE)"
        @zoomColumn="step(CUBE_PAGE_SIZE)"
      >
        <template #pick="{ rowKey, close }">
          <DimensionPicker
            alwaysOpen
            :nodes="nodes"
            :rootLabel="rootLabel"
            @select="
              pickDimension(rowKey, $event);
              close();
            "
            @expand="emit('expandNode', $event)"
          />
        </template>
      </PivotTable>
      <div class="flex gap-4 mt-2">
        <template v-for="{ at, noun, hasMore } in axes" :key="noun">
          <Button
            v-if="hasMore"
            type="text"
            size="small"
            :label="`Show more ${noun.toLowerCase()}`"
            :disabled="loading"
            @click="step(CUBE_PAGE_SIZE, at)"
          />
        </template>
      </div>
    </template>

    <CubeQueryLog :id="panelId" :log="log" />
  </section>
</template>
