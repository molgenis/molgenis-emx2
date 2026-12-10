<script setup lang="ts">
import { ref } from "vue";
import PieChart from "./PieChart.vue";
import ComponentActions from "../ComponentActions.vue";
import type { IStatisticalCharts } from "../../../../types/cms.ts";
import {
  actionsToolbarShowDelay,
  actionsToolbarHideDelay,
} from "../../../utils/cms/constants.ts";

const props = withDefaults(
  defineProps<IStatisticalCharts & { isEditable?: boolean }>(),
  {
    isEditable: false,
  }
);

const emit = defineEmits(["add", "edit", "delete", "move"]);
const showMenu = ref<boolean>(false);
</script>

<template>
  <VMenu
    v-if="isEditable"
    v-model:show="showMenu"
    :popperTriggers="['hover', 'focus']"
    :delay="{ show: actionsToolbarShowDelay, hide: actionsToolbarHideDelay }"
    placement="bottom-start"
    noAutoFocus
  >
    <template #popper>
      <ComponentActions
        name="PieCharts"
        :id="`${id}-toolbar`"
        :aria-controls="id"
        @add="$emit('add')"
        @edit="$emit('edit')"
        @delete="$emit('delete')"
        @move="$emit('move', $event)"
      />
    </template>
    <p v-if="!chartData" class="text-title-contrast">
      No data available to build the chart. Go to
      <a href="../../StatisticalChartData" class="underline">
        Chart data table
      </a>
      to add data. Labels must be placed in the <em>xValue</em> column and
      values go in the <em>yValue</em> column.
    </p>
    <div v-else class="group relative">
      <PieChart v-bind="props">
        <template #additionalChartInfo>
          <a
            :href="`../../StatisticalChartData?displayedInChart.id=${id}`"
            target="_blank"
            class="text-title-contrast flex justify-start items-center gap-1 underline -mb-2.5"
          >
            <span>edit chart data</span>
            <BaseIcon name="ExternalLink" :width="16" />
          </a>
        </template>
      </PieChart>
    </div>
  </VMenu>
  <PieChart v-else-if="!isEditable && chartData" v-bind="props" />
</template>
