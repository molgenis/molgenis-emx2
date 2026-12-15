<script setup lang="ts">
import {
  type IColumn,
  type IRow,
} from "../../../../../metadata-utils/src/types";
import { computed } from "vue";
import type { cellPayload } from "../../../../types/types";
import { plainValue, rowHeading } from "../../../utils/displayUtils";
import Pairs from "./Pairs.vue";
import ValueEMX2 from "../../value/EMX2.vue";

const DESCRIPTION_LINES = 4;

const props = defineProps<{
  rows: IRow[];
  titleColumn?: IColumn;
  subtitleColumn?: IColumn;
  descriptionColumn?: IColumn;
  detailColumns?: IColumn[];
  logoColumn?: IColumn;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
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
      props.subtitleColumn,
      props.logoColumn
    ),
  }))
);
</script>

<template>
  <div class="@container">
    <ul
      class="grid grid-cols-1 pt-px @2xl:grid-cols-2 @2xl:pl-px [&>li]:-mt-px @2xl:[&>li]:-ml-px"
      role="list"
    >
      <li
        v-for="({ row, heading }, rowIndex) in headedRows"
        :key="rowIndex"
        class="border p-5 @2xl:p-11"
      >
        <img
          v-if="heading.logoUrl"
          :src="heading.logoUrl"
          :alt="plainValue(row, heading.title)"
          class="mb-3 block h-16 w-auto max-w-full object-contain object-left"
        />
        <h4 class="font-extrabold text-record-heading">
          <NuxtLink
            v-if="linkTo"
            :to="linkTo(row)"
            class="text-link hover:underline hover:bg-link-hover"
          >
            <ValueEMX2
              v-if="heading.title"
              :metadata="heading.title"
              :data="row[heading.title.id]"
            />
          </NuxtLink>
          <button
            v-else-if="rowClick && heading.title"
            type="button"
            class="text-left hover:cursor-pointer text-link hover:underline hover:bg-link-hover"
            @click="rowClick(row)"
          >
            <ValueEMX2
              :metadata="heading.title"
              :data="row[heading.title.id]"
            />
          </button>
          <ValueEMX2
            v-else-if="heading.title"
            :metadata="heading.title"
            :data="row[heading.title.id]"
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
            :maxLines="DESCRIPTION_LINES"
          />
        </div>
        <Pairs
          v-if="detailColumns?.length"
          :columns="detailColumns"
          :row="row"
          @valueClick="$emit('valueClick', $event)"
        />
      </li>
    </ul>
  </div>
</template>
