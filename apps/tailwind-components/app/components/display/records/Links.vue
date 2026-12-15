<script setup lang="ts">
import type { IColumn, IRow } from "../../../../../metadata-utils/src/types";
import type { cellPayload } from "../../../../types/types";
import LinkList from "./LinkList.vue";

defineProps<{
  rows: IRow[];
  titleColumn?: IColumn;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
  navLabel?: string;
}>();

defineEmits<{
  (e: "valueClick", payload: cellPayload): void;
}>();
</script>

<template>
  <LinkList
    :rows="rows"
    :titleColumn="titleColumn"
    :linkTo="linkTo"
    :rowClick="rowClick"
    @valueClick="$emit('valueClick', $event)"
    :navLabel="navLabel"
    inline
  />
</template>
