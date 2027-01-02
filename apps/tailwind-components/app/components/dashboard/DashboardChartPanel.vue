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
import type { IDashboardPanel } from "../../../types/dashboard";
import {
  useDashboardLoad,
  watchDashboardLoad,
  type GroupByQuery,
  type IGroupByLogEntry,
} from "../../composables/useDashboardLoad";
import {
  canSelect,
  groupByCount,
  isPicked,
  labelsOf,
  planAxis,
  type IAxis,
  type IAxisGroup,
  type PageCache,
} from "../../utils/dashboard/axis";
import { chooseChart } from "../../utils/dashboard/dimension";
import {
  buildTotalQuery,
  GROUP_BY_PAGE_SIZE,
} from "../../utils/dashboard/query";
import { barsBox } from "../../utils/dashboard/barScroll";
import { pieLayout } from "../../utils/dashboard/pieLayout";
import { countTitle } from "../../utils/dashboard/pivot";
import { categoricalColors, mutedColor } from "../../utils/viz";
import Button from "../Button.vue";
import Message from "../Message.vue";
import DashboardHiddenMark from "./DashboardHiddenMark.vue";
import DashboardHiddenNote from "./DashboardHiddenNote.vue";
import DashboardWatermark from "./DashboardWatermark.vue";
import PieChart from "../viz/PieChart/PieChart.vue";
import ColumnChart from "../viz/ColumnChart/ColumnChart.vue";
import ChartLegend from "../viz/ChartLegend/ChartLegend.vue";

type ChartPanel = Extract<IDashboardPanel, { kind: "chart" }>;

interface IDashboardChartPanelProps {
  root: string;
  rootLabel?: string;
  panel: ChartPanel;
  filter?: Record<string, unknown>;
  query: GroupByQuery;
  columns: IColumn[];
}

interface IPanelData {
  total: number;
  axis: IAxis;
}

const BAR_COLOR = categoricalColors[1]!;
const UNSELECTED_ALPHA = "66";
const OUTLINE_COLOR = "var(--chart-text)";

const props = defineProps<IDashboardChartPanelProps>();

const emit = defineEmits<{
  "update:panel": [panel: ChartPanel];
  labels: [labels: Record<string, string>];
  log: [entries: IGroupByLogEntry[]];
}>();

const cache: PageCache = new Map();
const offset = ref(0);
const { data, error, loading, log, run } = useDashboardLoad<IPanelData>(
  () => props.query
);

const chartArea = useTemplateRef<HTMLElement>("chartArea");
const chartBox = useTemplateRef<HTMLElement>("chartBox");
const pieRoot = ref<HTMLElement | null>(null);
const chartWrap = useTemplateRef<HTMLElement>("chartWrap");
const totalRow = useTemplateRef<HTMLElement>("totalRow");
const { width: areaWidth } = useElementSize(chartArea);
const { height: wrapHeight } = useElementSize(chartWrap);
const { height: totalHeight } = useElementSize(totalRow);
const TOTAL_ROW_SPACE = 48;
const areaRoom = computed(() =>
  Math.max(
    0,
    wrapHeight.value -
      (totalHeight.value > 0 ? totalHeight.value + 8 : TOTAL_ROW_SPACE)
  )
);
const pieSlot = useTemplateRef<HTMLElement>("pieSlot");
const { width: pieSlotWidth } = useElementSize(pieSlot);
const { height: pieRootHeight } = useElementSize(pieRoot);
const PIE_MARGIN = 10;
const LABEL_CHAR_WIDTH = 9;
const chrome = ref<number | null>(null);
const legendShown = ref(0);
const legendNatural = ref(0);
const legendBeside = computed(
  () => areaRoom.value > 0 && areaWidth.value > areaRoom.value * 1.5
);

const measureLegend = () => {
  const list = pieRoot.value?.querySelector("ul");
  legendShown.value = list?.offsetHeight ?? 0;
  legendNatural.value = list?.scrollHeight ?? 0;
};
const findPieRoot = () => {
  pieRoot.value =
    chartBox.value?.querySelector<HTMLElement>("[data-pie-root]") ?? null;
  measureLegend();
};
onMounted(findPieRoot);
onUpdated(findPieRoot);

watch(pieRootHeight, (drawn) => {
  if (drawn > 0) {
    measureLegend();
    chrome.value = drawn - pieHeight.value - legendShown.value;
  }
});

const labelRoom = computed(
  () =>
    String(Math.max(0, ...Object.values(pieData.value))).length *
      LABEL_CHAR_WIDTH +
    LABEL_CHAR_WIDTH
);

const pieRoomOf = computed(() =>
  chrome.value === null || areaRoom.value <= 0
    ? null
    : pieLayout({
        areaRoom: areaRoom.value,
        chrome: chrome.value,
        legend: legendNatural.value,
        widthCap: pieSlotWidth.value - 2 * (labelRoom.value - PIE_MARGIN),
      })
);
const pieHeight = computed(() => pieRoomOf.value?.pieHeight ?? 320);
const barRow = computed(() =>
  barData.value.some((bar) => bar.xValue.length > 28) ? 48 : 36
);
const moreLabel = `Show next ${GROUP_BY_PAGE_SIZE}`;
const barsHeight = computed(() =>
  Math.max(
    160,
    barRow.value * (barData.value.length + (data.value?.axis.hasMore ? 1 : 0)) +
      50
  )
);

const chartKind = computed(() => chooseChart(props.columns));
const barsArea = computed(() =>
  barsBox(
    barsHeight.value,
    areaRoom.value,
    barData.value.length + (data.value?.axis.hasMore ? 1 : 0)
  )
);
const chartId = computed(() =>
  `dashboard-chart-${props.panel.id}`.replace(/[^\w-]/g, "")
);
const title = computed(() =>
  countTitle(props.rootLabel ?? props.root, [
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
      },
      offset.value,
      cache
    );
    const responses = await ask({
      root: buildTotalQuery(root, props.filter),
      ...plan.queries,
    });
    return {
      total: groupByCount(responses.root, root),
      axis: plan.read(responses),
    };
  });
}

watchDashboardLoad(
  () =>
    JSON.stringify([
      props.filter,
      props.columns.map((column) => column.id),
      props.root,
    ]),
  () => offset.value,
  () => {
    cache.clear();
    offset.value = 0;
  },
  load
);

watch(log, () => emit("log", log.value), { immediate: true });

const hidingNone = computed(() => props.panel.hideNone === true);

const groups = computed(
  () =>
    data.value?.axis.groups.filter(
      (group) => !group.hidden && !(hidingNone.value && group.kind === "none")
    ) ?? []
);

const noneHidden = computed(
  () =>
    hidingNone.value &&
    (data.value?.axis.groups ?? []).some(
      (group) => group.kind === "none" && group.count > 0
    )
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
    page(GROUP_BY_PAGE_SIZE);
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

const emptyKeys = computed(() =>
  groups.value
    .filter((group) => group.kind === "none")
    .map((group) => group.key)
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
</script>

<template>
  <section
    class="flex flex-col h-full border border-theme rounded-alt p-3 bg-content text-record-value"
    :aria-label="title"
    :aria-busy="loading"
  >
    <header class="flex flex-wrap items-center gap-x-4 gap-y-1 mb-2 shrink-0">
      <h3 class="text-record-heading font-bold min-w-32 flex-1 break-words">
        {{ title }}
      </h3>
      <slot name="actions" />
    </header>

    <div ref="chartWrap" class="relative isolate min-h-0 flex flex-1 flex-col">
      <div
        class="relative min-h-0 flex flex-1 flex-col overflow-auto"
        role="region"
        tabindex="0"
        :aria-label="`${title}, content`"
      >
        <div v-if="error" role="alert">
          <Message :id="`${chartId}-error`" invalid>{{ error }}</Message>
          <Button type="text" size="small" label="Try again" @click="load()" />
        </div>

        <template v-else-if="data">
          <div
            ref="chartArea"
            class="chart relative isolate min-h-24 flex-none"
            :style="
              chartKind === 'pie'
                ? { '--legend-max': `${pieRoomOf?.legendMax ?? 72}px` }
                : { height: `${barsArea.height}px` }
            "
          >
            <div
              ref="chartBox"
              class="overflow-auto"
              :class="chartKind === 'pie' ? 'relative' : 'absolute inset-0'"
              :data-chart-scroll="chartKind !== 'pie' ? '' : undefined"
              :role="
                chartKind !== 'pie' && barsArea.scrolls ? 'region' : undefined
              "
              :aria-label="
                chartKind !== 'pie' && barsArea.scrolls
                  ? `Bars of ${title}`
                  : undefined
              "
              :tabindex="
                chartKind !== 'pie' && barsArea.scrolls ? 0 : undefined
              "
              :style="
                chartKind === 'pie' ? { maxHeight: `${areaRoom}px` } : undefined
              "
            >
              <div
                v-if="chartKind === 'pie'"
                class="flex items-center gap-3"
                :class="legendBeside ? '' : 'flex-col'"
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
                    :mutedKeys="emptyKeys"
                    :showValuesAsPercentages="false"
                    :clickEventsAreEnabled="true"
                    @slice-clicked="pick(Object.keys($event)[0] ?? '')"
                  />
                </div>
                <ChartLegend
                  v-if="legendBeside"
                  :legendId="chartId"
                  :data="pieColors"
                  :mutedKeys="emptyKeys"
                  stackLegend
                  class="max-w-[45%] shrink-0 overflow-y-auto"
                  :style="{ maxHeight: `${areaRoom}px` }"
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
                  @more-clicked="page(GROUP_BY_PAGE_SIZE)"
                  :topMargin="8"
                  stickyAxis
                  :chartHeight="barsArea.chart"
                />
              </div>
            </div>
          </div>

          <div
            ref="totalRow"
            class="relative flex flex-wrap items-baseline gap-x-4 gap-y-1 mt-2 min-h-10 pr-28 shrink-0"
          >
            <DashboardWatermark />
            <p>
              Total: {{ data.total }}<DashboardHiddenMark v-if="noneHidden" />
            </p>
            <p v-if="data.axis.whole !== null">
              Within the other {{ data.axis.whole }} of {{ data.total }}
            </p>
            <Button
              v-if="data.axis.whole !== null"
              type="text"
              size="tiny"
              label="Back"
              :disabled="loading"
              @click="page(-GROUP_BY_PAGE_SIZE)"
            />
            <DashboardHiddenNote v-if="noneHidden" class="basis-full" />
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
.chart :deep(.bars) {
  gap: 0;
}
.chart :deep(.bars svg[id]) {
  width: 100%;
}
.chart :deep(ul) {
  max-height: var(--legend-max, 4.5rem);
  overflow-y: auto;
}
</style>
