<script setup lang="ts">
import { computed } from "vue";
import { isReferenceType } from "../../../../../metadata-utils/src";
import type { IColumn, IRow } from "../../../../../metadata-utils/src/types";
import type { cellPayload } from "../../../../types/types";
import { isEmptyValue } from "../../../utils/displayUtils";
import ValueEMX2 from "../../value/EMX2.vue";

const OWN_CONTROL_TYPES = new Set([
  "ONTOLOGY",
  "ONTOLOGY_ARRAY",
  "HYPERLINK",
  "HYPERLINK_ARRAY",
  "EMAIL",
  "EMAIL_ARRAY",
  "FILE",
]);

const props = defineProps<{
  row: IRow;
  column: IColumn;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
  linkClass: string;
}>();

defineEmits<{
  (e: "valueClick", payload: cellPayload): void;
}>();

const value = computed(() => props.row[props.column.id]);

// A value that renders its own link or button cannot sit inside another one.
const wrappable = computed(
  () =>
    !isEmptyValue(value.value) &&
    !isReferenceType(props.column.columnType) &&
    !OWN_CONTROL_TYPES.has(props.column.columnType)
);
</script>

<template>
  <NuxtLink v-if="wrappable && linkTo" :to="linkTo(row)" :class="linkClass">
    <ValueEMX2 :metadata="column" :data="value" />
  </NuxtLink>
  <button
    v-else-if="wrappable && rowClick"
    type="button"
    class="text-left hover:cursor-pointer"
    :class="linkClass"
    @click="rowClick(row)"
  >
    <ValueEMX2 :metadata="column" :data="value" />
  </button>
  <ValueEMX2
    v-else
    :metadata="column"
    :data="value"
    @valueClick="$emit('valueClick', $event)"
  />
</template>
