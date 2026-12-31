<script setup lang="ts">
import type { IColumn, IRow } from "../../../../../metadata-utils/src/types";
import type { cellPayload } from "../../../../types/types";
import { titleText } from "../../../utils/displayUtils";
import ValueEMX2 from "../../value/EMX2.vue";
import RowTitle from "./RowTitle.vue";
import Table from "../../Table.vue";
import TableRow from "../../TableRow.vue";
import TableHeadRow from "../../TableHeadRow.vue";
import TableCell from "../../TableCell.vue";
import TableHead from "../../TableHead.vue";

defineProps<{
  rows: IRow[];
  titleTemplate: string;
  titleHeader: string;
  columns: IColumn[];
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
}>();

defineEmits<{
  (e: "valueClick", payload: cellPayload): void;
}>();
</script>

<template>
  <div
    class="overflow-x-auto sm:[&_:is(th,td):first-child]:pl-0 [&_th]:pt-0 [&_th]:align-top"
  >
    <Table>
      <template #head>
        <TableHeadRow stacked>
          <TableHead>
            {{ titleHeader }}
          </TableHead>
          <TableHead v-for="column in columns" :key="column.id">
            {{ column.label || column.id }}
          </TableHead>
        </TableHeadRow>
      </template>
      <template #body>
        <TableRow v-for="(row, rowIndex) in rows" :key="rowIndex" stacked>
          <TableCell stacked :label="titleHeader">
            <RowTitle
              :row="row"
              :text="titleText(row, titleTemplate)"
              :linkTo="linkTo"
              :rowClick="rowClick"
              linkClass="text-link underline"
            />
          </TableCell>
          <TableCell
            v-for="column in columns"
            :key="column.id"
            stacked
            :label="column.label || column.id"
          >
            <ValueEMX2
              :metadata="column"
              :data="row[column.id]"
              @valueClick="$emit('valueClick', $event)"
            />
          </TableCell>
        </TableRow>
      </template>
    </Table>
  </div>
</template>
