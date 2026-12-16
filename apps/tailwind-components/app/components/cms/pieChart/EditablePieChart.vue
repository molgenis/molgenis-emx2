<script setup lang="ts">
import { ref } from "vue";
import PieChart from "./PieChart.vue";
import ComponentActions from "../ComponentActions.vue";

import {
  actionsToolbarShowDelay,
  actionsToolbarHideDelay,
} from "../../../utils/cms/constants.ts";

import type { IStatisticalCharts } from "../../../../types/cms.ts";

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
    <div
      v-if="!chartData"
      class="bg-neutral text-neutral rounded-base p-2.5"
      role="status"
    >
      <p>
        Data is not yet available to build a {{ chartType.name.toLowerCase() }}.
        Go to the
        <a href="../../StatisticalChartData" class="underline"> Chart data </a>
        table to get started. When entering data, place labels in the
        <em>xValue</em> column and the values in the <em>yValue</em> column.
      </p>
    </div>
    <div v-else class="group relative">
      <PieChart v-bind="props" class="mb-2.5">
        <template #additionalChartInfo>
          <a
            :href="`../../StatisticalChartData?displayedInChart.id=${id}`"
            target="_blank"
            class="text-title-contrast flex justify-start items-center gap-1 underline mt-0 mb-1"
          >
            <span>edit chart data</span>
            <BaseIcon name="ExternalLink" :width="16" />
          </a>
        </template>
      </PieChart>
    </div>
  </VMenu>
  <PieChart
    v-else-if="!isEditable && chartData"
    v-bind="props"
    class="mb-2.5"
  />
</template>
