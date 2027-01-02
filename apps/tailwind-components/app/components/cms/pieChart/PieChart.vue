<script setup lang="ts">
import { computed } from "vue";

import PieChart from "../../viz/PieChart/PieChart.vue";

import { ColorPaletteGenerator } from "../../../utils/viz/ColorPaletteGenerator.ts";
import type { IStatisticalCharts, IChartData } from "../../../../types/cms.ts";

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
  enableClickEvents: false,
  enableHoverEvents: true,
});

defineEmits(["slice-clicked"]);

const rows = computed<IChartData[]>(() =>
  [...(props.chartData ?? [])].sort(
    (curr, next) => parseFloat(next.yValue) - parseFloat(curr.yValue)
  )
);

function rounded(row: IChartData): string {
  return row.yValue.includes(".")
    ? Number.parseFloat(row.yValue).toFixed(2)
    : row.yValue;
}

const data = computed(() =>
  Object.fromEntries(
    rows.value.map((row) => [row.xValue, Number(rounded(row))])
  )
);

const keyLabels = computed(() =>
  Object.fromEntries(
    rows.value.map((row) => [row.xValue, row.xLabel || row.xValue])
  )
);

const valueLabels = computed(() =>
  Object.fromEntries(
    rows.value.map((row) => [row.xValue, row.yLabel || rounded(row)])
  )
);

const colorPalette = computed(
  () =>
    ColorPaletteGenerator({
      data: rows.value,
      axisDomains: Object.keys(data.value),
      colorPalette: props.colorPalette,
      fillColor: props.fillColor,
      isGroupedChart: true,
    }).legendData
);
</script>

<template>
  <PieChart
    :id="id"
    :title="chartTitle"
    :description="chartDescription"
    :width="chartWidth"
    :height="chartHeight"
    :margins="pieChartMargins"
    :data="data"
    :keyLabels="keyLabels"
    :valueLabels="valueLabels"
    :colorPalette="colorPalette"
    :strokeColor="strokeColor"
    :asDonutChart="pieChartAsDonutChart"
    :showLabels="showPieChartLabels"
    :showValues="showPieChartValues"
    :hoverEventsAreEnabled="enableHoverEvents"
    :clickEventsAreEnabled="enableClickEvents"
    :legendIsEnabled="legendIsEnabled"
    :legendPosition="legendPosition?.name === 'bottom' ? 'bottom' : 'top'"
    :legendHoverEventsAreEnabled="enableHoverEvents"
    @slice-clicked="$emit('slice-clicked', $event)"
  >
    <template #additionalChartInfo>
      <slot name="additionalChartInfo"></slot>
    </template>
  </PieChart>
</template>
