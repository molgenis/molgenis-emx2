<script setup lang="ts">
import {
  type IColumn,
  type IRow,
} from "../../../../../metadata-utils/src/types";
import { computed } from "vue";
import type { cellPayload } from "../../../../types/types";
import {
  rowHeading,
  titleText,
  type RowLabel,
} from "../../../utils/displayUtils";
import Pairs from "./Pairs.vue";
import CardList from "../../CardList.vue";
import CardListItem from "../../CardListItem.vue";
import ValueEMX2 from "../../value/EMX2.vue";
import RowTitle from "./RowTitle.vue";

const props = defineProps<{
  rows: IRow[];
  titleColumn?: IColumn;
  rowLabel?: RowLabel;
  subtitleColumn?: IColumn;
  descriptionColumn?: IColumn;
  detailColumns?: IColumn[];
  logoColumn?: IColumn;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
  showEmpty?: boolean;
}>();

defineEmits<{
  (e: "valueClick", payload: cellPayload): void;
}>();

const headedRows = computed(() =>
  props.rows.map((row) => ({
    row,
    heading: rowHeading(
      row,
      props.titleColumn,
      props.rowLabel?.template,
      props.subtitleColumn,
      props.logoColumn
    ),
  }))
);
</script>

<template>
  <CardList role="list">
    <CardListItem
      v-for="({ row, heading }, rowIndex) in headedRows"
      :key="rowIndex"
    >
      <div class="py-12.5 px-5 lg:px-12.5">
        <img
          v-if="heading.logoUrl"
          :src="heading.logoUrl"
          :alt="titleText(row, heading)"
          class="float-right ml-4 mb-2 max-h-16 max-w-[40%] object-contain"
        />
        <h4 class="font-extrabold text-record-heading">
          <RowTitle
            v-if="heading.title || heading.template"
            :row="row"
            :column="heading.title"
            :template="heading.template"
            :linkTo="linkTo"
            :rowClick="rowClick"
            linkClass="text-link hover:underline hover:bg-link-hover"
            @valueClick="$emit('valueClick', $event)"
          />
        </h4>
        <span
          v-if="heading.subtitle"
          class="mt-1.5 block md:inline text-record-value"
        >
          <ValueEMX2
            :metadata="heading.subtitle"
            :data="row[heading.subtitle.id]"
            @valueClick="$emit('valueClick', $event)"
          />
        </span>
        <div v-if="descriptionColumn" class="mt-1 text-record-value">
          <ValueEMX2
            :metadata="descriptionColumn"
            :data="row[descriptionColumn.id]"
            @valueClick="$emit('valueClick', $event)"
          />
        </div>
        <Pairs
          v-if="detailColumns?.length"
          wide
          :columns="detailColumns"
          :row="row"
          @valueClick="$emit('valueClick', $event)"
          :showEmpty="showEmpty"
        />
      </div>
    </CardListItem>
  </CardList>
</template>
