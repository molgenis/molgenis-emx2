<script setup lang="ts">
import type { IColumn, IRow } from "../../../../../metadata-utils/src/types";
import type { cellPayload } from "../../../../types/types";
import { computed } from "vue";
import ValueEMX2 from "../../value/EMX2.vue";
import type { RowLabel } from "../../../utils/displayUtils";
import RowTitle from "./RowTitle.vue";
import Table from "../../Table.vue";
import TableRow from "../../TableRow.vue";
import TableHeadRow from "../../TableHeadRow.vue";
import TableCell from "../../TableCell.vue";
import TableHead from "../../TableHead.vue";

const props = defineProps<{
  rows: IRow[];
  titleColumn?: IColumn;
  rowLabel?: RowLabel;
  columns: IColumn[];
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
}>();

defineEmits<{
  (e: "valueClick", payload: cellPayload): void;
}>();

const titleLabel = computed(() =>
  props.titleColumn
    ? props.titleColumn.label || props.titleColumn.id
    : props.rowLabel?.label
);

const otherColumns = computed(() =>
  props.columns.filter((column) => column.id !== props.titleColumn?.id)
);
</script>

<template>
  <div
    class="overflow-x-auto sm:[&_:is(th,td):first-child]:pl-0 [&_th]:pt-0 [&_th]:align-top"
  >
    <Table>
      <template #head>
        <TableHeadRow stacked>
          <TableHead v-if="titleColumn || rowLabel">
            {{ titleLabel }}
          </TableHead>
          <TableHead v-for="column in otherColumns" :key="column.id">
            {{ column.label || column.id }}
          </TableHead>
        </TableHeadRow>
      </template>
      <template #body>
        <TableRow v-for="(row, rowIndex) in rows" :key="rowIndex" stacked>
          <TableCell v-if="titleColumn || rowLabel" stacked :label="titleLabel">
            <RowTitle
              :row="row"
              :column="titleColumn"
              :template="rowLabel?.template"
              :linkTo="linkTo"
              :rowClick="rowClick"
              linkClass="text-link underline"
              @valueClick="$emit('valueClick', $event)"
            />
          </TableCell>
          <TableCell
            v-for="column in otherColumns"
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
