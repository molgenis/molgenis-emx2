<script setup lang="ts">
import { useElementSize } from "@vueuse/core";
import {
  computed,
  onMounted,
  onUpdated,
  ref,
  useTemplateRef,
  watch,
} from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubePanel } from "../../../types/cube";
import {
  useCubeLoad,
  watchCube,
  type CubeQuery,
  type ICubeLogEntry,
} from "../../composables/useCubeLoad";
import {
  canSelect,
  cubeCount,
  isPicked,
  labelsOf,
  planAxis,
  type IAxis,
  type IAxisGroup,
  type PageCache,
} from "../../utils/cube/axis";
import { chooseChart } from "../../utils/cube/dimension";
import { buildTotalQuery, CUBE_PAGE_SIZE } from "../../utils/cube/query";
import { countTitle } from "../../utils/cube/pivot";
import { categoricalColors, mutedColor } from "../../utils/viz";
import Button from "../Button.vue";
import InputCheckbox from "../input/Checkbox.vue";
import Message from "../Message.vue";
import Table from "../Table.vue";
import TableCell from "../TableCell.vue";
import TableHead from "../TableHead.vue";
import TableHeadRow from "../TableHeadRow.vue";
import TableRow from "../TableRow.vue";
import CubeWatermark from "./CubeWatermark.vue";
import PieChart from "../viz/PieChart/PieChart.vue";
import ColumnChart from "../viz/ColumnChart/ColumnChart.vue";
import ChartLegend from "../viz/ChartLegend/ChartLegend.vue";

type ChartPanel = Extract<ICubePanel, { kind: "chart" }>;

interface ICubePanelProps {
  root: string;
  panel: ChartPanel;
  filter?: Record<string, unknown>;
  query: CubeQuery;
  columns: IColumn[];
}

interface IPanelData {
  total: number;
  axis: IAxis;
}

const BAR_COLOR = categoricalColors[1]!;
const UNSELECTED_ALPHA = "66";
const OUTLINE_COLOR = "var(--chart-text)";

const props = defineProps<ICubePanelProps>();

const emit = defineEmits<{
  "update:panel": [panel: ChartPanel];
  labels: [labels: Record<string, string>];
  log: [entries: ICubeLogEntry[]];
}>();

const cache: PageCache = new Map();
const offset = ref(0);
const { data, error, loading, log, run } = useCubeLoad<IPanelData>(
  () => props.query
);

const chartArea = useTemplateRef<HTMLElement>("chartArea");
const chartBox = useTemplateRef<HTMLElement>("chartBox");
const pieRoot = ref<HTMLElement | null>(null);
const { width: areaWidth, height: areaHeight } = useElementSize(chartArea);
const pieSlot = useTemplateRef<HTMLElement>("pieSlot");
const { width: pieSlotWidth } = useElementSize(pieSlot);
const { height: pieRootHeight } = useElementSize(pieRoot);
const MIN_PIE_HEIGHT = 100;
const PIE_MARGIN = 10;
const LABEL_CHAR_WIDTH = 9;
const overhead = ref<number | null>(null);
const legendBeside = computed(
  () => areaHeight.value > 0 && areaWidth.value > areaHeight.value * 1.5
);

const findPieRoot = () => {
  pieRoot.value =
    chartBox.value?.querySelector<HTMLElement>("[data-pie-root]") ?? null;
};
onMounted(findPieRoot);
onUpdated(findPieRoot);

watch(pieRootHeight, (drawn) => {
  if (drawn > 0) overhead.value = drawn - pieHeight.value;
});

const labelRoom = computed(
  () =>
    String(Math.max(0, ...Object.values(pieData.value))).length *
      LABEL_CHAR_WIDTH +
    LABEL_CHAR_WIDTH
);

const pieHeight = computed(() => {
  if (overhead.value === null || areaHeight.value <= 0) return 320;
  const widthCap = pieSlotWidth.value - 2 * (labelRoom.value - PIE_MARGIN);
  const fit = Math.min(areaHeight.value - overhead.value, widthCap);
  return Math.max(MIN_PIE_HEIGHT, Math.round(fit));
});
const barRow = computed(() =>
  barData.value.some((bar) => bar.xValue.length > 28) ? 48 : 36
);
const moreLabel = `Show next ${CUBE_PAGE_SIZE}`;
const barsHeight = computed(() =>
  Math.max(
    160,
    barRow.value * (barData.value.length + (data.value?.axis.hasMore ? 1 : 0)) +
      50
  )
);

const chartKind = computed(() => chooseChart(props.columns, props.panel.order));
const chartId = computed(() =>
  `cube-chart-${props.panel.id}`.replace(/[^\w-]/g, "")
);
const title = computed(() =>
  countTitle(props.root, [
    props.columns.map((column) => column.label ?? column.id).join(" › "),
  ])
);

function load() {
  return run(async (ask) => {
    const root = props.root;
    const plan = planAxis(
      {
        root,
        columns: props.columns,
        filter: props.filter,
        order: props.panel.order,
      },
      offset.value,
      cache
    );
    const responses = await ask({
      root: buildTotalQuery(root, props.filter),
      ...plan.queries,
    });
    return {
      total: cubeCount(responses.root, root),
      axis: plan.read(responses),
    };
  });
}

watchCube(
  () =>
    JSON.stringify([
      props.filter,
      props.columns.map((column) => column.id),
      props.root,
      props.panel.order,
    ]),
  () => offset.value,
  () => {
    cache.clear();
    offset.value = 0;
  },
  load
);

watch(log, () => emit("log", log.value), { immediate: true });

const groups = computed(
  () => data.value?.axis.groups.filter((group) => !group.hidden) ?? []
);

watch(groups, () => emit("labels", labelsOf(groups.value)), {
  immediate: true,
});

const selected = computed<(string | null)[]>((previous) => {
  const next = props.panel.selected;
  return previous?.length === next.length &&
    previous.every((id, i) => id === next[i])
    ? previous
    : next;
});

const isSelected = (group: IAxisGroup) => isPicked(group, selected.value);

const anySelected = computed(() => groups.value.some(isSelected));

function pick(key: string) {
  const group = groups.value.find((entry) => entry.key === key);
  if (!group) return;
  if (group.kind === "rest") {
    page(CUBE_PAGE_SIZE);
    return;
  }
  if (!canSelect(group)) return;
  const next = selected.value.includes(group.id)
    ? selected.value.filter((entry) => entry !== group.id)
    : [...selected.value, group.id];
  emit("update:panel", { ...props.panel, selected: next });
}

function page(step: number) {
  if (!data.value || loading.value) return;
  offset.value = Math.max(0, offset.value + step);
}

const pieData = computed<Record<string, number>>(() =>
  Object.fromEntries(groups.value.map((group) => [group.key, group.count]))
);

const groupColors = new Map<string, string>();

function colorOf(key: string): string {
  let color = groupColors.get(key);
  if (color === undefined) {
    color =
      categoricalColors[groupColors.size % categoricalColors.length] ??
      "currentColor";
    groupColors.set(key, color);
  }
  return color;
}

const pieColors = computed<Record<string, string>>(() =>
  Object.fromEntries(
    groups.value.map((group) => {
      const color = colorOf(group.key);
      return [
        group.key,
        anySelected.value && !isSelected(group)
          ? `${color}${UNSELECTED_ALPHA}`
          : color,
      ];
    })
  )
);

const outlinedKeys = computed(() =>
  groups.value.filter(isSelected).map((group) => group.key)
);

const inertIds = computed(() =>
  groups.value
    .filter((group) => group.kind === "none" && !canSelect(group))
    .map((group) => group.key)
);

const barData = computed(() =>
  groups.value.map((group) => ({
    id: group.key,
    xValue: `${group.label} (${group.count})`,
    yValue: String(group.count),
    fillColor: anySelected.value && !isSelected(group) ? mutedColor : BAR_COLOR,
    strokeColor: isSelected(group) ? OUTLINE_COLOR : undefined,
  }))
);

function share(group: IAxisGroup): string {
  const whole = data.value?.axis.whole ?? data.value?.total ?? 0;
  return whole > 0 ? `${((group.count / whole) * 100).toFixed(1)}%` : "–";
}
</script>

<template>
  <section
    class="flex flex-col h-full border border-theme rounded-3px p-3 bg-content text-record-value"
    :aria-label="title"
    :aria-busy="loading"
  >
    <header class="flex flex-wrap items-center gap-x-4 gap-y-1 mb-2 shrink-0">
      <h3 class="text-record-heading font-bold min-w-32 flex-1 break-words">
        {{ title }}
      </h3>
      <slot name="actions" />
    </header>

    <div class="relative isolate min-h-0 flex-1 flex flex-col">
      <CubeWatermark v-if="data && panel.view === 'table'" />
      <div
        class="relative min-h-0 flex-1 flex flex-col overflow-auto"
        role="region"
        tabindex="0"
        :aria-label="`${title}, content`"
      >
        <div v-if="error" role="alert">
          <Message :id="`${chartId}-error`" invalid>{{ error }}</Message>
          <Button type="text" size="small" label="Try again" @click="load()" />
        </div>

        <template v-else-if="data">
          <Table v-if="panel.view === 'table'">
            <template #head>
              <TableHeadRow>
                <TableHead scope="col">Group</TableHead>
                <TableHead scope="col">Count</TableHead>
                <TableHead scope="col">Share</TableHead>
              </TableHeadRow>
            </template>
            <template #body>
              <TableRow v-for="group in groups" :key="group.key" disabled>
                <TableCell>
                  <Button
                    v-if="group.kind === 'rest'"
                    type="text"
                    size="tiny"
                    :label="group.label"
                    @click="pick(group.key)"
                  />
                  <label
                    v-else-if="canSelect(group)"
                    class="flex items-center gap-2 font-normal text-table-row hover:cursor-pointer"
                  >
                    <InputCheckbox
                      :modelValue="isSelected(group)"
                      @update:modelValue="pick(group.key)"
                    />
                    {{ group.label }}
                  </label>
                  <span v-else class="font-normal text-table-row">
                    {{ group.label }}
                  </span>
                </TableCell>
                <TableCell>{{ group.count }}</TableCell>
                <TableCell>{{ share(group) }}</TableCell>
              </TableRow>
              <TableRow v-if="data.axis.hasMore" disabled>
                <TableCell :colspan="3">
                  <Button
                    type="text"
                    size="tiny"
                    :label="moreLabel"
                    :disabled="loading"
                    @click="page(CUBE_PAGE_SIZE)"
                  />
                </TableCell>
              </TableRow>
            </template>
          </Table>

          <div
            v-else
            ref="chartArea"
            class="chart relative isolate flex-[1_1_20rem] min-h-24"
          >
            <CubeWatermark />
            <div ref="chartBox" class="absolute inset-0 overflow-auto">
              <div
                v-if="chartKind === 'pie'"
                class="flex items-center gap-3"
                :class="legendBeside ? 'h-full' : 'flex-col'"
              >
                <div
                  ref="pieSlot"
                  :class="legendBeside ? 'min-w-0 flex-1' : 'w-full'"
                >
                  <PieChart
                    data-pie-root
                    :key="`${legendBeside}-${Math.round(pieSlotWidth)}`"
                    :legendIsEnabled="!legendBeside"
                    :id="chartId"
                    :title="title"
                    :margins="PIE_MARGIN"
                    :labelGap="18"
                    :showLabels="false"
                    :height="pieHeight"
                    :data="pieData"
                    :colorPalette="pieColors"
                    :outlinedKeys="outlinedKeys"
                    :showValuesAsPercentages="false"
                    :clickEventsAreEnabled="true"
                    @slice-clicked="pick(Object.keys($event)[0] ?? '')"
                  />
                </div>
                <ChartLegend
                  v-if="legendBeside"
                  :legendId="chartId"
                  :data="pieColors"
                  stackLegend
                  class="max-h-full max-w-[45%] shrink-0 overflow-y-auto"
                />
              </div>
              <div v-else>
                <ColumnChart
                  class="bars"
                  :id="chartId"
                  :chartType="{ name: 'ColumnChart' }"
                  :chartTitle="title"
                  :chartData="barData"
                  :inertIds="inertIds"
                  :fillColor="BAR_COLOR"
                  :enableClickEvents="true"
                  @column-clicked="pick($event.id)"
                  x="xValue"
                  y="yValue"
                  :horizontal="true"
                  :fullLabels="true"
                  :moreLabel="data.axis.hasMore ? moreLabel : undefined"
                  @more-clicked="page(CUBE_PAGE_SIZE)"
                  :topMargin="8"
                  :chartHeight="barsHeight"
                />
              </div>
            </div>
          </div>

          <div
            class="flex flex-wrap items-baseline gap-x-4 gap-y-1 mt-2 shrink-0"
          >
            <p>Total: {{ data.total }}</p>
            <p v-if="data.axis.whole !== null">
              Within the other {{ data.axis.whole }} of {{ data.total }}
            </p>
            <Button
              v-if="data.axis.whole !== null"
              type="text"
              size="tiny"
              label="Back"
              :disabled="loading"
              @click="page(-CUBE_PAGE_SIZE)"
            />
          </div>
        </template>
      </div>
    </div>
  </section>
</template>

<style scoped>
.chart :deep([id$="-context-title"]) {
  display: none;
}
.chart :deep(.bars svg[id]) {
  width: 100%;
}
.chart :deep(ul) {
  max-height: 4.5rem;
  overflow-y: auto;
}
</style>
