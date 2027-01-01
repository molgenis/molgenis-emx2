<script setup lang="ts">
import { computed, watch } from "vue";
import {
  useDashboardLoad,
  type GroupByQuery,
} from "../../composables/useDashboardLoad";
import { groupByCount } from "../../utils/dashboard/axis";
import { NONE_LABEL } from "../../utils/dashboard/dimension";
import type { GroupByFilter } from "../../utils/dashboard/filter";
import { buildTotalQuery } from "../../utils/dashboard/query";
import ButtonText from "../button/Text.vue";

interface IDashboardHiddenNote {
  root: string;
  rootLabel: string;
  title: string;
  baseFilter?: GroupByFilter;
  filter?: GroupByFilter;
  query: GroupByQuery;
}

const props = defineProps<IDashboardHiddenNote>();
const emit = defineEmits<{ show: [] }>();

const { data, run } = useDashboardLoad<number>(() => props.query);

const hidden = computed(() => data.value ?? 0);

watch(
  () => JSON.stringify([props.root, props.baseFilter, props.filter]),
  () =>
    run(async (ask) => {
      const answer = await ask({
        all: buildTotalQuery(props.root, props.baseFilter),
        kept: buildTotalQuery(props.root, props.filter),
      });
      return (
        groupByCount(answer.all, props.root) -
        groupByCount(answer.kept, props.root)
      );
    }),
  { immediate: true }
);
</script>

<template>
  <div
    v-if="hidden > 0"
    data-hidden-note
    class="mt-2 flex shrink-0 flex-wrap items-center gap-1"
  >
    <p class="text-body-sm italic text-input-description">
      {{ hidden }} {{ rootLabel.toLowerCase() }} with {{ NONE_LABEL }} hidden
    </p>
    <ButtonText
      type="button"
      class="text-input underline"
      :aria-label="`Show ${NONE_LABEL} in ${title}`"
      @click="emit('show')"
    >
      (show)
    </ButtonText>
  </div>
</template>
