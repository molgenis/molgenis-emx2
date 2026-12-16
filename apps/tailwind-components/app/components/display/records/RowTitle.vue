<script setup lang="ts">
import { computed } from "vue";
import type { IColumn, IRow } from "../../../../../metadata-utils/src/types";
import type { cellPayload } from "../../../../types/types";
import { isEmptyValue } from "../../../utils/displayUtils";
import ValueEMX2 from "../../value/EMX2.vue";

const PLAIN_TEXT_TYPES = new Set([
  "STRING",
  "AUTO_ID",
  "UUID",
  "PERIOD",
  "ENUM",
  "INT",
  "NON_NEGATIVE_INT",
  "LONG",
  "DECIMAL",
  "BOOL",
  "DATE",
  "DATETIME",
  "TEXT",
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

// A TEXT title shows as plain text, so no show-more button sits inside the title's link or button.
const titleColumn = computed<IColumn>(() =>
  props.column.columnType === "TEXT"
    ? { ...props.column, columnType: "STRING" }
    : props.column
);

// Other types render their own link or button, which cannot sit inside another one.
const wrappable = computed(
  () =>
    !isEmptyValue(value.value) && PLAIN_TEXT_TYPES.has(props.column.columnType)
);
</script>

<template>
  <NuxtLink v-if="wrappable && linkTo" :to="linkTo(row)" :class="linkClass">
    <ValueEMX2 :metadata="titleColumn" :data="value" />
  </NuxtLink>
  <button
    v-else-if="wrappable && rowClick"
    type="button"
    class="text-left hover:cursor-pointer"
    :class="linkClass"
    @click="rowClick(row)"
  >
    <ValueEMX2 :metadata="titleColumn" :data="value" />
  </button>
  <ValueEMX2
    v-else
    :metadata="column"
    :data="value"
    @valueClick="$emit('valueClick', $event)"
  />
</template>
