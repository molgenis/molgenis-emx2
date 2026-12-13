<script lang="ts" setup>
import { ref } from "vue";

import PieChart from "../../components/viz/PieChart/PieChart.vue";
import Button from "../../components/Button.vue";
import ComponentOutput from "../../components/story/ComponentOutput.vue";

const data = {
  "Group A": 48,
  "Group B": 32,
  "Group C": 11,
  Other: 9,
};

const twelveGroups = Object.fromEntries(
  Array.from({ length: 12 }, (_, i) => [`Group ${i + 1}`, 12 - i])
);
const showTwelveGroups = ref<boolean>(false);

const clickedSlice = ref<Record<string, number>>();
</script>
<template>
  <div class="h-auto">
    <PieChart
      id="pie-chart-demo"
      title="Recruitment overview"
      description="Group assignment after randomization (n=100)"
      :data="showTwelveGroups ? twelveGroups : data"
      :as-donut-chart="true"
      :click-events-are-enabled="true"
      :hover-events-are-enabled="true"
      :legend-is-enabled="true"
      legend-position="bottom"
      :show-values="true"
      :show-labels="true"
      @slice-clicked="clickedSlice = $event"
    />
    <Button
      type="secondary"
      size="small"
      :label="showTwelveGroups ? 'Show 4 groups' : 'Show 12 groups'"
      @click="showTwelveGroups = !showTwelveGroups"
    />
    <ComponentOutput class="mt-2.5">
      Clicked segment: {{ clickedSlice }}
    </ComponentOutput>
  </div>
</template>
