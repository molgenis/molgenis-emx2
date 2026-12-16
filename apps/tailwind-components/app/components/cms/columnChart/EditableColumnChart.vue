<script setup lang="ts">
import { ref } from "vue";
import ColumnChart from "../../../components/viz/ColumnChart/ColumnChart.vue";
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
        name="ColumnCharts"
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
        table to get started.
      </p>
    </div>
    <div v-else class="group relative">
      <ColumnChart v-bind="props">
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
      </ColumnChart>
    </div>
  </VMenu>
  <ColumnChart v-else-if="!isEditable && chartData" v-bind="props" />
</template>
