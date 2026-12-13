<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubePanel, ICubeRow } from "../../../types/cube";
import {
  chooseChart,
  classifyPath,
  computeNone,
  computeRest,
  mapGroups,
  type ICubeGroup,
} from "../../utils/cube/dimension";
import {
  buildCubeQuery,
  buildTotalQuery,
  buildWithValueQuery,
  CUBE_PAGE_SIZE,
} from "../../utils/cube/query";
import { categoricalColors, mutedColor } from "../../utils/viz";
import Button from "../Button.vue";
import Message from "../Message.vue";
import PieChart from "../viz/PieChart/PieChart.vue";
import ColumnChart from "../viz/ColumnChart/ColumnChart.vue";

type ChartPanel = Extract<ICubePanel, { kind: "chart" }>;

interface ICubePanelProps {
  panel: ChartPanel;
  filter?: Record<string, unknown>;
  query: (query: string, signal: AbortSignal) => Promise<unknown>;
  columns: IColumn[];
  offset?: number;
}

interface IQueryLogEntry {
  query: string;
  response: string;
}

interface IPanelData {
  total: number;
  groups: ICubeGroup[];
  idByKey: Map<string, string | null>;
  restKey: string | null;
  hasMore: boolean;
}

const BAR_COLOR = categoricalColors[1]!;

const props = withDefaults(defineProps<ICubePanelProps>(), { offset: 0 });

const emit = defineEmits<{
  "update:panel": [panel: ChartPanel];
  "update:offset": [offset: number];
}>();

const data = ref<IPanelData | null>(null);
const log = ref<IQueryLogEntry[]>([]);
const error = ref<string | null>(null);
const loading = ref(false);
const queryOpen = ref(false);
const copyState = ref<"idle" | "copied" | "failed">("idle");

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

let controller: AbortController | null = null;

function rowsOf(response: unknown): ICubeRow[] {
  const rows =
    typeof response === "object" && response !== null
      ? Reflect.get(response, `${rootTableId.value}_cube`)
      : undefined;
  if (!Array.isArray(rows)) {
    throw new Error(
      `The answer holds no ${rootTableId.value}_cube list. Open Show query to see it.`
    );
  }
  return rows;
}

function pageOffsets(): number[] {
  if (chartKind.value === "valueBars") return [];
  const last = Math.floor(props.offset / CUBE_PAGE_SIZE);
  return Array.from({ length: last + 1 }, (_, i) => i * CUBE_PAGE_SIZE);
}

function buildQueries(): string[] {
  const { filter, columns } = props;
  const root = rootTableId.value;
  if (chartKind.value === "valueBars") {
    return [
      buildTotalQuery(root, filter),
      buildCubeQuery(root, columns, { filter }),
    ];
  }
  const pages = pageOffsets().map((offset) =>
    buildCubeQuery(root, columns, { filter, offset })
  );
  const withValue = overlaps.value
    ? []
    : [buildWithValueQuery(root, columns, filter)];
  return [buildTotalQuery(root, filter), ...withValue, ...pages];
}

function countOf(response: unknown): number {
  return rowsOf(response)[0]?._count ?? 0;
}

function toPanelData(responses: unknown[]): IPanelData {
  const total = countOf(responses[0]);
  if (chartKind.value === "valueBars") {
    const rows = rowsOf(responses[1]);
    return {
      total,
      ...mapGroups(rows, path.value),
      restKey: null,
      hasMore: false,
    };
  }
  const withValue = overlaps.value ? [] : [responses[1]];
  const pages = responses.slice(1 + withValue.length).map(rowsOf);
  const shown = overlaps.value ? pages.flat() : pages[pages.length - 1] ?? [];
  const lastPage = pages[pages.length - 1] ?? [];
  if (overlaps.value) {
    return {
      total,
      ...mapGroups(shown, path.value),
      restKey: null,
      hasMore: lastPage.length === CUBE_PAGE_SIZE,
    };
  }
  const none = computeNone(total, countOf(withValue[0]));
  const seen = pages.flat().map((row) => row._count ?? 0);
  const rest = computeRest("split", total, seen, none) ?? 0;
  const noneRows: ICubeRow[] = none > 0 ? [{ _count: none }] : [];
  const { groups, idByKey } = mapGroups([...shown, ...noneRows], path.value);
  if (rest <= 0)
    return { total, groups, idByKey, restKey: null, hasMore: false };
  let restKey = "rest";
  for (let n = 2; idByKey.has(restKey); n++) restKey = `rest (${n})`;
  const at = groups.length - noneRows.length;
  groups.splice(at, 0, { key: restKey, label: restKey, count: rest });
  return { total, groups, idByKey, restKey, hasMore: false };
}

function describeError(reason: unknown): string {
  return reason instanceof Error ? reason.message : String(reason);
}

async function load() {
  controller?.abort();
  const own = new AbortController();
  controller = own;
  loading.value = true;
  let queries: string[];
  try {
    queries = buildQueries();
  } catch (reason) {
    console.error("Cube panel could not build its queries", reason);
    loading.value = false;
    data.value = null;
    error.value = describeError(reason);
    return;
  }
  const settled = await Promise.allSettled(
    queries.map((text) => props.query(text, own.signal))
  );
  if (own.signal.aborted) return;
  loading.value = false;
  log.value = queries.map((query, i) => {
    const result = settled[i]!;
    return {
      query,
      response:
        result.status === "fulfilled"
          ? JSON.stringify(result.value, null, 2)
          : describeError(result.reason),
    };
  });
  try {
    const responses: unknown[] = [];
    for (const result of settled) {
      if (result.status === "rejected") throw result.reason;
      responses.push(result.value);
    }
    data.value = toPanelData(responses);
    error.value = null;
  } catch (reason) {
    console.error("Cube panel query failed", reason);
    data.value = null;
    error.value = describeError(reason);
  }
}

watch(
  () =>
    JSON.stringify([props.filter, props.offset, path.value, rootTableId.value]),
  load,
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
    emit("update:offset", props.offset + CUBE_PAGE_SIZE);
    return;
  }
  const id = data.value.idByKey.get(key);
  if (id === undefined) return;
  const selected = selectedIds.value.includes(id)
    ? selectedIds.value.filter((entry) => entry !== id)
    : [...selectedIds.value, id];
  emit("update:panel", { ...props.panel, selected });
}

function setView(view: ChartPanel["view"]) {
  emit("update:panel", { ...props.panel, view });
}

const pieData = computed<Record<string, number>>(() =>
  Object.fromEntries(
    (data.value?.groups ?? []).map((group) => [group.key, group.count ?? 0])
  )
);

const pieColors = computed<Record<string, string>>(() =>
  Object.fromEntries(
    (data.value?.groups ?? []).map((group, i) => [
      group.key,
      anySelected.value && !isSelected(group)
        ? mutedColor
        : categoricalColors[i % categoricalColors.length]!,
    ])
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
  const total = data.value?.total ?? 0;
  return total > 0
    ? `${(((group.count ?? 0) / total) * 100).toFixed(1)}%`
    : "–";
}

async function copyQueries() {
  const text = log.value
    .map((entry) => `${entry.query}\n${entry.response}`)
    .join("\n\n");
  try {
    await navigator.clipboard.writeText(text);
    copyState.value = "copied";
  } catch (reason) {
    console.error("Could not copy the queries", reason);
    copyState.value = "failed";
  }
}
</script>

<template>
  <section
    class="border border-theme rounded-3px p-4 bg-content text-record-value"
    :aria-labelledby="`${chartId}-title`"
    :aria-busy="loading"
  >
    <header class="flex items-center justify-between gap-2 mb-2">
      <h3
        :id="`${chartId}-title`"
        class="text-record-heading font-bold"
        :class="{ 'sr-only': data && panel.view === 'chart' }"
      >
        {{ title }}
      </h3>
      <Button
        v-if="data"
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
      <p v-if="overlaps" class="mb-2 text-sm">
        A record can be in more than one group, so the fractions can add up to
        more than 100%.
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
          v-if="offset > 0 && !overlaps"
          type="text"
          size="small"
          label="Back"
          @click="emit('update:offset', Math.max(0, offset - CUBE_PAGE_SIZE))"
        />
        <Button
          v-if="data.hasMore"
          type="text"
          size="small"
          label="Show more"
          @click="emit('update:offset', offset + CUBE_PAGE_SIZE)"
        />
      </div>
    </template>

    <div class="mt-4">
      <Button
        type="text"
        size="small"
        :label="queryOpen ? 'Hide query' : 'Show query'"
        :aria-expanded="queryOpen"
        :aria-controls="`${chartId}-queries`"
        @click="queryOpen = !queryOpen"
      />
      <div v-if="queryOpen" :id="`${chartId}-queries`">
        <Button type="text" size="small" label="Copy" @click="copyQueries" />
        <span role="status" class="text-sm">
          {{
            copyState === "copied"
              ? "Copied"
              : copyState === "failed"
              ? "Could not copy. Select the text and copy it by hand."
              : ""
          }}
        </span>
        <template v-for="(entry, i) in log" :key="i">
          <pre data-query class="whitespace-pre-wrap break-all text-sm">{{
            entry.query
          }}</pre>
          <pre
            data-response
            class="whitespace-pre-wrap break-all text-sm mb-2"
            >{{ entry.response }}</pre
          >
        </template>
      </div>
    </div>
  </section>
</template>
