<script setup lang="ts">
import type { IColumn, IRow } from "../../../../../metadata-utils/src/types";
import type { cellPayload } from "../../../../types/types";
import type { RowLabel } from "../../../utils/displayUtils";
import RowTitle from "./RowTitle.vue";

withDefaults(
  defineProps<{
    rows: IRow[];
    titleColumn?: IColumn;
    rowLabel?: RowLabel;
    linkTo?: (row: IRow) => string;
    rowClick?: (row: IRow) => void;
    navLabel?: string;
    inline?: boolean;
  }>(),
  {
    navLabel: "Records",
    inline: false,
  }
);

defineEmits<{
  (e: "valueClick", payload: cellPayload): void;
}>();
</script>

<template>
  <component
    :is="linkTo ? 'nav' : 'div'"
    :aria-label="linkTo ? navLabel : undefined"
  >
    <ul
      :class="inline ? 'list-none' : 'grid gap-1 pl-4 list-disc list-outside'"
    >
      <li
        v-for="(row, rowIndex) in rows"
        :key="rowIndex"
        :class="inline ? 'inline' : undefined"
      >
        <RowTitle
          v-if="titleColumn || rowLabel"
          :row="row"
          :column="titleColumn"
          :template="rowLabel?.template"
          :linkTo="linkTo"
          :rowClick="rowClick"
          linkClass="text-link underline"
          @valueClick="$emit('valueClick', $event)"
        />
        <span v-if="inline && rowIndex < rows.length - 1">, </span>
      </li>
    </ul>
  </component>
</template>
