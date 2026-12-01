<script setup lang="ts">
import { computed } from "vue";
import { computedAsync } from "@vueuse/core";
import DynamicComponentWidth from "../DynamicComponentWidth.vue";
import { getAggregationQueryResult } from "../../../utils/cms/buildAggregationQuery.ts";
import type { IDataHighlights } from "../../../../types/cms";
import type { ICmsComponentWidths } from "../../../../types/CmsComponents";

const props = withDefaults(defineProps<IDataHighlights>(), {
  highlightValue: 0,
});

const url = computed<string>(() => {
  return props.highlightValueSchema
    ? `/${props.highlightValueSchema}/graphql`
    : "/graphql";
});

const internalHighlightValue = computedAsync<string | number>(async () => {
  if (props.retrieveValueFromTable) {
    return await getAggregationQueryResult({
      url: url.value,
      table: props.highlightValueTable as string,
      column: props.highlightValueColumn,
      filter: props.highlightValueFilter,
      method: props.highlightValueAggregationType?.name as string,
    });
  }
  return props.highlightValue;
});
</script>

<template>
  <DynamicComponentWidth
    :id="id"
    :width="(highlightWidth?.name as ICmsComponentWidths)"
  >
    <data
      :value="internalHighlightValue"
      class="block py-2.5 px-5 text-title font-display items-center border border-theme rounded-base"
    >
      <span class="block text-heading-lg truncate">{{ highlightLabel }}</span>
      <span
        class="block text-heading-6xl text-center leading-none py-1 truncate"
      >
        {{ internalHighlightValue }}
      </span>
    </data>
  </DynamicComponentWidth>
</template>
