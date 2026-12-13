<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubePanel, ICubeRow } from "../../../types/cube";
import {
  chooseChart,
  classifyPath,
  mapGroups,
  type ICubeGroup,
} from "../../utils/cube/dimension";
import {
  buildCubeQuery,
  buildTotalQuery,
  buildWithValueQuery,
  CUBE_PAGE_SIZE,
  pageGroupRows,
} from "../../utils/cube/query";
import { assembleGroups, type IAssembledGroups } from "../../utils/cube/rest";
import { categoricalColors, mutedColor } from "../../utils/viz";
import Button from "../Button.vue";
import Message from "../Message.vue";
import CubeQueryLog from "./CubeQueryLog.vue";
import PieChart from "../viz/PieChart/PieChart.vue";
import ColumnChart from "../viz/ColumnChart/ColumnChart.vue";

type ChartPanel = Extract<ICubePanel, { kind: "chart" }>;
type JobKey = "total" | "withValue" | number;

interface ICubePanelProps {
  panel: ChartPanel;
  filter?: Record<string, unknown>;
  query: (query: string, signal: AbortSignal) => Promise<unknown>;
  columns: IColumn[];
  offset?: number;
}

interface IQueryJob {
  key: JobKey;
  query: string;
}

interface IPanelData extends IAssembledGroups {
  total: number;
  offset: number;
}

const BAR_COLOR = categoricalColors[1]!;

const props = withDefaults(defineProps<ICubePanelProps>(), { offset: 0 });

const emit = defineEmits<{
  "update:panel": [panel: ChartPanel];
  "update:offset": [offset: number];
}>();

const data = ref<IPanelData | null>(null);
const log = ref<{ query: string; response: string }[]>([]);
const error = ref<string | null>(null);
const loading = ref(false);

const path = computed(() => props.columns.map((column) => column.id));
const rootTableId = computed(() => props.panel.dimension.rootTableId);
const chartKind = computed(() => chooseChart(props.columns));
const overlaps = computed(() => classifyPath(props.columns) === "overlap");
const chartId = computed(() =>
  `cube-chart-${props.panel.id}`.replace(/[^\w-]/g, "")
);
const title = computed(() =>
  props.columns.map((column) => column.label ?? column.id).join(" > ")
);
const showsChart = computed(() => data.value && props.panel.view === "chart");

let controller: AbortController | null = null;
let pageCache = new Map<number, ICubeRow[]>();

function rowsOf(response: unknown): ICubeRow[] {
  const rows =
    typeof response === "object" && response !== null
      ? Reflect.get(response, `${rootTableId.value}_cube`)
      : undefined;
  if (!Array.isArray(rows)) {
    throw new Error(
      `The response holds no ${rootTableId.value}_cube list. Open Show query to see it.`
    );
  }
  return rows;
}

function countOf(response: unknown): number {
  return rowsOf(response)[0]?._count ?? 0;
}

function pageRows(response: unknown, pageOffset: number): ICubeRow[] {
  const rows = rowsOf(response);
  return chartKind.value === "valueBars"
    ? rows
    : pageGroupRows(rows, props.columns, pageOffset);
}

function pageOffsets(offset: number): number[] {
  if (chartKind.value === "valueBars") return [0];
  return Array.from(
    { length: Math.floor(offset / CUBE_PAGE_SIZE) + 1 },
    (_, i) => i * CUBE_PAGE_SIZE
  );
}

function planJobs(offset: number): IQueryJob[] {
  const { filter, columns } = props;
  const root = rootTableId.value;
  const jobs: IQueryJob[] = [
    { key: "total", query: buildTotalQuery(root, filter) },
  ];
  if (chartKind.value !== "valueBars") {
    jobs.push({
      key: "withValue",
      query: buildWithValueQuery(root, columns, filter),
    });
  }
  for (const pageOffset of pageOffsets(offset)) {
    if (pageCache.has(pageOffset)) continue;
    const paging =
      chartKind.value === "valueBars" ? {} : { offset: pageOffset };
    jobs.push({
      key: pageOffset,
      query: buildCubeQuery(root, columns, { filter, ...paging }),
    });
  }
  return jobs;
}

function toPanelData(
  responses: Map<JobKey, unknown>,
  offset: number
): IPanelData {
  const total = countOf(responses.get("total"));
  const pages = pageOffsets(offset).map((pageOffset) => {
    const fetched = responses.get(pageOffset);
    const rows =
      fetched === undefined
        ? pageCache.get(pageOffset)
        : pageRows(fetched, pageOffset);
    if (rows === undefined) throw new Error(`Page ${pageOffset} is missing`);
    return rows;
  });
  if (chartKind.value === "valueBars") {
    const mapped = mapGroups(pages[0] ?? [], path.value);
    return {
      ...mapped,
      total,
      offset,
      restKey: null,
      hasMore: false,
      whole: total,
      zoomed: false,
    };
  }
  const assembled = assembleGroups(overlaps.value ? "overlap" : "split", {
    total,
    withValue: countOf(responses.get("withValue")),
    pages,
    path: path.value,
  });
  return { ...assembled, total, offset };
}

function describeError(reason: unknown): string {
  return reason instanceof Error ? reason.message : String(reason);
}

async function load(offset: number) {
  controller?.abort();
  const own = new AbortController();
  controller = own;
  loading.value = true;
  let jobs: IQueryJob[];
  try {
    jobs = planJobs(offset);
  } catch (reason) {
    console.error("Cube panel could not build its queries", reason);
    loading.value = false;
    data.value = null;
    error.value = describeError(reason);
    return;
  }
  const settled = await Promise.allSettled(
    jobs.map((job) => props.query(job.query, own.signal))
  );
  if (own.signal.aborted) return;
  loading.value = false;
  log.value = jobs.map((job, i) => {
    const result = settled[i]!;
    return {
      query: job.query,
      response:
        result.status === "fulfilled"
          ? JSON.stringify(result.value, null, 2)
          : describeError(result.reason),
    };
  });
  try {
    const responses = new Map<JobKey, unknown>();
    settled.forEach((result, i) => {
      if (result.status === "rejected") throw result.reason;
      responses.set(jobs[i]!.key, result.value);
    });
    data.value = toPanelData(responses, offset);
    jobs.forEach((job) => {
      if (typeof job.key === "number") {
        pageCache.set(job.key, pageRows(responses.get(job.key), job.key));
      }
    });
    error.value = null;
  } catch (reason) {
    console.error("Cube panel query failed", reason);
    data.value = null;
    error.value = describeError(reason);
  }
}

const filterKey = computed(() =>
  JSON.stringify([props.filter, path.value, rootTableId.value])
);
let loadedFilterKey: string | null = null;
let loadedKey: string | null = null;

watch(
  [filterKey, () => props.offset],
  () => {
    const filterChanged =
      loadedFilterKey !== null && loadedFilterKey !== filterKey.value;
    if (filterChanged) {
      pageCache = new Map();
      if (props.offset !== 0) emit("update:offset", 0);
    }
    const offset = filterChanged ? 0 : props.offset;
    loadedFilterKey = filterKey.value;
    const key = JSON.stringify([filterKey.value, offset]);
    if (key === loadedKey) return;
    loadedKey = key;
    load(offset);
  },
  { immediate: true }
);

onBeforeUnmount(() => {
  controller?.abort();
});

const selectedIds = computed(() => props.panel.selected);

function isSelected(group: ICubeGroup): boolean {
  const id = data.value?.idByKey.get(group.key);
  return (
    group.key !== data.value?.restKey &&
    id !== undefined &&
    selectedIds.value.includes(id)
  );
}

const anySelected = computed(
  () => data.value?.groups.some(isSelected) ?? false
);

function pick(key: string) {
  if (!data.value) return;
  if (key === data.value.restKey) {
    page(CUBE_PAGE_SIZE);
    return;
  }
  const id = data.value.idByKey.get(key);
  if (id === undefined) return;
  const selected = selectedIds.value.includes(id)
    ? selectedIds.value.filter((entry) => entry !== id)
    : [...selectedIds.value, id];
  emit("update:panel", { ...props.panel, selected });
}

function page(step: number) {
  if (!data.value || loading.value) return;
  emit("update:offset", Math.max(0, data.value.offset + step));
}

const selectedLabels = computed(() =>
  (data.value?.groups ?? []).filter(isSelected).map((group) => group.label)
);

function setView(view: ChartPanel["view"]) {
  emit("update:panel", { ...props.panel, view });
}

const pieData = computed<Record<string, number>>(() =>
  Object.fromEntries(
    (data.value?.groups ?? []).map((group) => [group.key, group.count ?? 0])
  )
);

const groupColors = new Map<string, string>();

function colorOf(key: string): string {
  let color = groupColors.get(key);
  if (color === undefined) {
    color = categoricalColors[groupColors.size % categoricalColors.length]!;
    groupColors.set(key, color);
  }
  return color;
}

const pieColors = computed<Record<string, string>>(() =>
  Object.fromEntries(
    (data.value?.groups ?? []).map((group) => {
      const color = colorOf(group.key);
      return [
        group.key,
        anySelected.value && !isSelected(group) ? mutedColor : color,
      ];
    })
  )
);

const barData = computed(() =>
  (data.value?.groups ?? []).map((group) => ({
    id: group.key,
    xValue: group.label,
    yValue: String(group.count ?? 0),
    fillColor: anySelected.value && !isSelected(group) ? mutedColor : BAR_COLOR,
  }))
);

function share(group: ICubeGroup): string {
  const total = data.value?.whole ?? 0;
  return total > 0
    ? `${(((group.count ?? 0) / total) * 100).toFixed(1)}%`
    : "–";
}
</script>

<template>
  <section
    class="border border-theme rounded-3px p-4 bg-content text-record-value"
    :aria-label="title"
    :aria-busy="loading"
  >
    <header class="flex items-center gap-2 mb-2">
      <h3 v-if="!showsChart" class="text-record-heading font-bold">
        {{ title }}
      </h3>
      <Button
        v-if="data"
        class="ml-auto"
        type="text"
        size="small"
        :label="panel.view === 'chart' ? 'Show table' : 'Show chart'"
        @click="setView(panel.view === 'chart' ? 'table' : 'chart')"
      />
    </header>

    <div v-if="error" role="alert">
      <Message :id="`${chartId}-error`" invalid>{{ error }}</Message>
    </div>

    <template v-else-if="data">
      <p class="mb-2">Total: {{ data.total }}</p>
      <p v-if="data.zoomed" class="mb-2">
        Within the other {{ data.whole }} of {{ data.total }}
      </p>
      <p v-if="overlaps" class="mb-2 text-sm">
        A record can be in more than one group, so the shares can add up to more
        than 100%.
      </p>
      <p v-if="selectedLabels.length" class="mb-2">
        Selected: {{ selectedLabels.join(", ") }}
      </p>

      <table v-if="panel.view === 'table'" class="w-full text-left">
        <thead>
          <tr>
            <th scope="col">Group</th>
            <th scope="col">Count</th>
            <th scope="col">Share</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="group in data.groups" :key="group.key">
            <td>
              <button
                type="button"
                class="text-link hover:underline focus-visible:underline"
                :aria-pressed="
                  group.key === data.restKey ? undefined : isSelected(group)
                "
                @click="pick(group.key)"
              >
                {{ group.label }}
              </button>
            </td>
            <td>{{ group.count }}</td>
            <td>{{ share(group) }}</td>
          </tr>
        </tbody>
      </table>

      <div v-else>
        <PieChart
          v-if="chartKind === 'pie'"
          :id="chartId"
          :title="title"
          :margins="40"
          :showLabels="false"
          :height="320"
          :data="pieData"
          :colorPalette="pieColors"
          :showValuesAsPercentages="false"
          :clickEventsAreEnabled="true"
          @slice-clicked="pick(Object.keys($event)[0]!)"
        />
        <ColumnChart
          v-else
          :id="chartId"
          :chartType="{ name: 'ColumnChart' }"
          :chartTitle="title"
          :chartData="barData"
          :fillColor="BAR_COLOR"
          :enableClickEvents="true"
          @column-clicked="pick($event.id)"
          x="xValue"
          y="yValue"
          :horizontal="true"
          :chartHeight="Math.max(160, 36 * barData.length + 70)"
        />
      </div>

      <div class="flex gap-2 mt-2">
        <Button
          v-if="data.offset > 0 && !overlaps"
          type="text"
          size="small"
          label="Back"
          :disabled="loading"
          @click="page(-CUBE_PAGE_SIZE)"
        />
        <Button
          v-if="data.hasMore"
          type="text"
          size="small"
          label="Show more"
          :disabled="loading"
          @click="page(CUBE_PAGE_SIZE)"
        />
      </div>
    </template>

    <CubeQueryLog :id="chartId" :log="log" />
  </section>
</template>
