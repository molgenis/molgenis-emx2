<script lang="ts" setup>
import { ref } from "vue";

import PieChart from "../../components/viz/PieChart/PieChart.vue";
import ComponentOutput from "../../components/story/ComponentOutput.vue";

import type { IChartData } from "../../../types/cms.ts";

const data = [
  { id: "group-a-value", xValue: "Group A", yValue: "48" },
  { id: "group-b-value", xValue: "Group B", yValue: "32" },
  { id: "group-c-value", xValue: "Group C", yValue: "11" },
  { id: "group-other-value", xValue: "Other", yValue: "9" },
] as IChartData[];

const clickedSlice = ref<Record<string, number>>();
</script>
<template>
  <div class="h-auto">
    <PieChart
      id="pie-chart-demo"
      :chartType="{ name: 'Pie chart' }"
      chartTitle="Recruitment overview"
      chartDescription="Group assignment after randomization (n=100)"
      :chartData="data"
      x="xValue"
      y="yValue"
      :pieChartAsDonutChart="true"
      :enableClickEvents="true"
      :enableHoverEvents="true"
      :legendIsEnabled="true"
      :showPieChartValues="true"
      :showPieChartLabels="true"
      @slice-clicked="clickedSlice = $event"
    />
    <ComponentOutput class="mt-2.5">
      Clicked segment: {{ clickedSlice }}
    </ComponentOutput>
  </div>
</template>
