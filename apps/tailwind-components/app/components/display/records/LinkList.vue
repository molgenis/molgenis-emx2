<script setup lang="ts">
import type { IRow } from "../../../../../metadata-utils/src/types";
import { titleText } from "../../../utils/displayUtils";
import RowTitle from "./RowTitle.vue";

withDefaults(
  defineProps<{
    rows: IRow[];
    titleTemplate: string;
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
          :row="row"
          :text="titleText(row, titleTemplate)"
          :linkTo="linkTo"
          :rowClick="rowClick"
          :linkClass="
            inline ? 'text-link underline' : 'block w-fit text-link underline'
          "
        />
        <span v-if="inline && rowIndex < rows.length - 1">, </span>
      </li>
    </ul>
  </component>
</template>
