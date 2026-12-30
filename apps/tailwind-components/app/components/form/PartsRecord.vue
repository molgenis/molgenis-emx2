<script setup lang="ts">
import type {
  columnValue,
  IColumn,
  IRow,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import useForm from "../../composables/useForm";
import Field from "../Field.vue";
import PartsList from "./PartsList.vue";

const props = withDefaults(
  defineProps<{
    table: ITableMetaData;
    tables: ITableMetaData[];
    values: IRow;
    path?: string;
    errors?: Record<string, string>;
    name?: string;
    disabled?: boolean;
  }>(),
  { path: "", errors: () => ({}) }
);

const form = useForm(props.table, props.values);

const columnPath = (column: IColumn) =>
  props.path ? `${props.path}.${column.id}` : column.id;
const fieldId = (column: IColumn) =>
  `setting-${columnPath(column).replace(/\W+/g, "-")}`;
const errorFor = (column: IColumn) =>
  props.errors[columnPath(column)] ??
  form.visibleColumnErrors.value[column.id] ??
  null;

function update(column: IColumn, value: columnValue) {
  form.values.value[column.id] = value;
  form.onUpdateColumn(column);
}
</script>

<template>
  <template v-for="column in form.visibleColumns.value" :key="column.id">
    <h3
      v-if="column.columnType === 'HEADING' || column.columnType === 'SECTION'"
      class="font-display text-heading-4xl text-form-header pt-6 pb-4"
    >
      {{ column.label }}
    </h3>
    <PartsList
      v-else-if="column.columnType === 'PARTS'"
      :id="fieldId(column)"
      :column="column"
      :tables="tables"
      :path="columnPath(column)"
      :errors="errors"
      :error="errorFor(column)"
      :ownerName="name"
      :disabled="disabled"
      :modelValue="(form.getValue(column.id) as IRow[] | null)"
      @update:modelValue="update(column, $event)"
    />
    <Field
      v-else
      class="pb-4"
      :id="fieldId(column)"
      :type="column.columnType"
      :label="column.label"
      :description="column.description"
      :required="form.requiredMap[column.id]?.value"
      :allowedValues="column.allowedValues"
      :disabled="disabled"
      :errorMessage="errorFor(column)"
      :invalid="!!errorFor(column)"
      :modelValue="form.getValue(column.id)"
      @update:modelValue="update(column, $event)"
      @blur="form.onBlurColumn(column)"
    />
  </template>
</template>
