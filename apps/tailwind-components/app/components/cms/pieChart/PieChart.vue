<script setup lang="ts">
import { useEventListener } from "@vueuse/core";
import { computed, useTemplateRef, ref, onMounted, watch } from "vue";

import {
  select,
  selectAll,
  scaleOrdinal,
  pie,
  arc,
  sort,
  interpolate,
} from "d3";
const d3 = {
  select,
  selectAll,
  scaleOrdinal,
  pie,
  arc,
  sort,
  interpolate,
};

import ChartTitle from "../../viz/ChartTitle.vue";
import ChartLegend from "../../viz/ChartLegend/ChartLegend.vue";

import { asRoundedString } from "../../../utils/viz/asRoundedString.ts";
import { ColorPaletteGenerator } from "../../../utils/viz/ColorPaletteGenerator.ts";
import type { IStatisticalCharts, IChartData } from "../../../../types/cms.ts";

type PieDataEntry = [name: string, d: number];

interface IInternalPieChartData {
  data: Record<string, number>;
  keyLabels: Record<string, string>;
  valueLabels: Record<string, string>;
}

interface ArcItemData {
  startAngle: number;
  endAngle: number;
  innerRadius: number;
  outerRadius: number;
}

const props = withDefaults(defineProps<IStatisticalCharts>(), {
  pieChartMargins: 25,
  pieChartAsDonutChart: true,
  showPieChartLabels: true,
  showPieChartValues: true,
  chartWidth: 300,
  chartHeight: 300,
  legendIsEnabled: true,
  legendIsHorizontal: true,
  showValuesOnLegendHoverEvent: true,
  enableHoverEvents: true,
});

const emits = defineEmits(["slice-clicked"]);

const container = useTemplateRef("container");
const parentElem = computed<HTMLElement>(() => {
  return container.value?.parentNode as HTMLElement;
});

const svg = ref(); // defined by d3.select
const chartArea = ref(); // defined by d3.select
const width = ref<number>(props.chartWidth);
const height = computed<number>(
  () => props.chartHeight - props.pieChartMargins
);

const generatorData = ref(); // defined by pie(...)
const legendData = ref<Record<string, string>>({});

const internalChartData = computed<IInternalPieChartData>(() => {
  const data = (props.chartData as IChartData[])
    .map((row) => {
      if (row.yValue.indexOf(".") > -1) {
        row.yValue = Number.parseFloat(row.yValue).toFixed(2);
      }
      return row;
    })
    .sort((curr: IChartData, next: IChartData) => {
      return parseFloat(next.yValue) - parseFloat(curr.yValue);
    });

  const pieData = data.map((row) => [row.xValue, row.yValue]);
  const keyLabels = data.map((row) => [row.xValue, row.xLabel || row.xValue]);
  const valueLabels = data.map((row) => [row.xValue, row.yLabel || row.yValue]);

  const output = {
    data: Object.fromEntries(pieData),
    keyLabels: Object.fromEntries(keyLabels),
    valueLabels: Object.fromEntries(valueLabels),
  };

  return output as IInternalPieChartData;
});

const arcGenerator = computed(() => {
  const arc = d3.arc().outerRadius(radius.value * 0.7);
  return props.pieChartAsDonutChart
    ? arc.innerRadius(radius.value * 0.375)
    : arc.innerRadius(0);
});

const labelGenerator = computed(() => {
  const r = props.pieChartAsDonutChart ? radius.value - 1 : radius.value * 0.8;
  return d3.arc().innerRadius(r).outerRadius(r);
});

const radius = computed<number>(() => {
  return Math.min(width.value, props.chartHeight) / 2 - props.pieChartMargins;
});

function createChartGenerator() {
  const p = d3
    .pie<PieDataEntry>()
    .sort(null)
    .value((d) => {
      return d[1];
    });
  return props.pieChartAsDonutChart ? p.padAngle(1 / radius.value) : p;
}

function setLabelPosition(value: ArcItemData) {
  const position = labelGenerator.value.centroid(value);
  const angle = value.startAngle + (value.endAngle - value.startAngle) / 2;
  position[0] = radius.value * 0.99 * (angle < Math.PI ? 1 : -1);
  return position;
}

function setSegmentLabel(value: string) {
  return internalChartData.value.keyLabels[value];
}

function setSegmentValue(value: string) {
  return internalChartData.value.valueLabels[value];
}

function setTextAnchor(value: Record<string, any>): string {
  const angle = value.startAngle + (value.endAngle - value.startAngle) / 2;
  return angle < Math.PI ? "start" : "end";
}

function setOffsetX(value: Record<string, any>): string {
  const angle = value.startAngle + (value.endAngle - value.startAngle) / 2;
  return angle < Math.PI ? "0.25em" : "-0.25em";
}

function onMouseOver(value: string) {
  const elem = chartArea.value.select(`g[data-group="${value}"] path`);
  elem.node().classList.add("scale-125");
}

function onMouseOut(value: string) {
  const elem = chartArea.value.select(`g[data-group="${value}"] path`);
  elem.node().classList.remove("scale-125");
}

function onClick(value: Record<string, any>) {
  const data: Record<string, number> = {};
  data[value.data[0]] = value.data[1];
  emits("slice-clicked", data);
}

const colorPalette = computed(() => {
  const domains = [...Object.keys(internalChartData.value.data)];
  const palette = ColorPaletteGenerator({
    data: props.chartData as IChartData[],
    axisDomains: domains,
    colorPalette: props.colorPalette,
    fillColor: props.fillColor,
    isGroupedChart: true,
  });

  legendData.value = palette.legendData as Record<string, string>;
  return palette.generator;
});

function addSliceEvents() {
  const slices = chartArea.value
    .selectAll("path.pie-segments")
    .data(internalChartData.value.data);

  if (props.enableClickEvents) {
    slices.on("click", (_: Event, value: Record<string, any>) =>
      onClick(value)
    );
  }

  if (props.enableHoverEvents) {
    slices
      .on("mouseover", (_: Event, value: Record<string, any>) => {
        onMouseOver(value.data[0]);
      })
      .on("mouseout", (_: Event, value: Record<string, any>) => {
        onMouseOut(value.data[0]);
      });
  }
}

function calculatePolylinePoints(value: ArcItemData): string {
  const centroid = arcGenerator.value.centroid(value);
  const outerCircleCentroid = labelGenerator.value.centroid(value);
  const labelPosition = labelGenerator.value.centroid(value);
  const angle = value.startAngle + (value.endAngle - value.startAngle) / 2;
  labelPosition[0] = radius.value * 0.95 * (angle < Math.PI ? 1 : -1);
  return `${centroid},${outerCircleCentroid},${labelPosition}`;
}

function renderChart() {
  svg.value = d3.select(`#${props.id}`);
  chartArea.value = svg.value.select("g.chart-area");
  width.value =
    (parentElem.value?.offsetWidth || props.chartWidth) - props.pieChartMargins;

  const pieChart = createChartGenerator();
  generatorData.value = pieChart(Object.entries(internalChartData.value.data));
  addSliceEvents();
}

onMounted(() => {
  renderChart();
  useEventListener("resize", renderChart);
});

watch(
  () => [props],
  () => renderChart(),
  { deep: true }
);
</script>

<template>
  <div
    ref="container"
    class="grid gap-2.5 w-full"
    :class="{
      chart_layout_default: !legendIsEnabled,
      chart_layout_with_legend_top:
        legendIsEnabled &&
        (legendPosition?.name === 'top' || legendPosition === undefined),
      chart_layout_with_legend_bottom:
        legendIsEnabled && legendPosition?.name === 'bottom',
    }"
  >
    <ChartTitle
      :id="`${id}-context`"
      :title="chartTitle"
      :description="chartDescription"
      style="grid-area: context"
    />
    <ChartLegend
      v-if="legendIsEnabled && legendData"
      :legendId="`${id}-legend`"
      :data="legendData"
      :enableHovering="enableHoverEvents"
      @legendItemMouseover="(value:string) => onMouseOver(value)"
      @legendItemMouseout="(value:string) => onMouseOut(value)"
      class="mb-2.5"
      :class="{
        'm-auto': legendIsEnabled && legendPosition?.name === 'bottom',
      }"
      style="grid-area: legend"
    />
    <div style="grid-area: chart">
      <slot name="additionalChartInfo"></slot>
      <svg
        :id="id"
        :width="width"
        :height="height"
        preserve-aspect-ratio="xMinYMin"
        :viewBox="`0 0 ${width} ${height}`"
      >
        <g
          class="chart-area"
          :transform="`translate(${width / 2}, ${height / 2})`"
        >
          <g
            v-for="row in generatorData"
            class="pie-group"
            :data-group="row.data[0]"
            :data-value="row.data[1]"
          >
            <path
              :d="(arcGenerator(row) as string)"
              :fill="colorPalette(row.data[0])"
              class="pie-segments"
              :class="{
                'stroke-chart-paths': !strokeColor,
                'cursor-pointer duration-300 ease-in-out':
                  enableClickEvents || enableHoverEvents,
              }"
              :stroke="strokeColor ? strokeColor : undefined"
            />
            <polyline
              v-if="showPieChartValues || showPieChartLabels"
              fill="none"
              :class="{
                'stroke-chart-paths': !strokeColor,
                'cursor-pointer': enableClickEvents || enableHoverEvents,
              }"
              :stroke="strokeColor ? strokeColor : undefined"
              :points="calculatePolylinePoints(row)"
            />
            <text
              v-if="showPieChartValues && showPieChartLabels"
              class="fill-chart-text"
              :y="setLabelPosition(row)[1]"
              :text-anchor="setTextAnchor(row)"
            >
              <tspan :x="setLabelPosition(row)[0]" :dx="setOffsetX(row)" dy="0">
                {{ setSegmentLabel(row.data[0]) }}
              </tspan>
              <tspan
                :x="setLabelPosition(row)[0]"
                :dx="setOffsetX(row)"
                dy="1.1em"
              >
                {{ setSegmentValue(row.data[0]) }}
              </tspan>
            </text>
            <text
              v-else-if="showPieChartLabels || showPieChartValues"
              class="fill-chart-text"
              :x="setLabelPosition(row)[0]"
              :y="setLabelPosition(row)[1]"
              :dx="setOffsetX(row)"
              dy="0.25em"
              :text-anchor="setTextAnchor(row)"
            >
              {{
                showPieChartValues && !showPieChartLabels
                  ? setSegmentValue(row.data[0])
                  : setSegmentLabel(row.data[0])
              }}
            </text>
          </g>
        </g>
      </svg>
    </div>
  </div>
</template>
