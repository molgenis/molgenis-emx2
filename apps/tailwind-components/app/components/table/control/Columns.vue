<template>
  <Button
    type="outline"
    icon="columns"
    label="Columns"
    :responsive-label="true"
    @click="open"
    class="h-50px"
  />
  <Modal
    v-model:visible="showModal"
    type="right"
    :background-accessible="false"
    maxWidth="max-w-md"
  >
    <div class="p-8 overflow-x-hidden">
      <div class="flex flex-row mb-5">
        <h2
          id="modal-title"
          class="uppercase text-heading-4xl font-display text-title-contrast"
        >
          Columns
        </h2>
        <Button
          type="text"
          size="small"
          label="Reset to default"
          icon="RestartAlt"
          class="ml-auto mr-0 pr-2 whitespace-nowrap"
          :onclick="resetToDefault"
        />
      </div>
      <InputSelect
        id="column-sorting-select"
        label="Sort by"
        class="mb-5"
        :modelValue="selectedSortMethod"
        :options="SORT_METHODS"
        @update:modelValue="handleSortMethodChanged"
      />

      <InputLabel
        for="select-all-columns"
        class="flex items-center gap-2 mb-3 text-title-contrast hover:cursor-pointer"
      >
        <Checkbox
          id="select-all-columns"
          :model-value="allColumnsSelected"
          :indeterminate="someColumnsSelected"
          @update:model-value="toggleAllColumns"
        />
        <span>{{ allColumnsSelected ? "Deselect all" : "Select all" }}</span>
      </InputLabel>

      <UseSortable
        v-model="columnsInColumnsSelectModal"
        @start="startOrderEvent"
        :options="{ animation: 150 }"
      >
        <div
          class="flex flex-row hover:cursor-grab"
          v-for="option in columnsInColumnsSelectModal"
          :key="option.column.id"
        >
          <InputLabel
            :for="`column-checkbox-group-${labelOf(option)}`"
            class="group flex justify-start items-center relative text-title-contrast"
          >
            <input
              type="checkbox"
              :id="`column-checkbox-group-${labelOf(option)}`"
              :value="option.visible"
              v-model="option.visible"
              class="ml-4 mt-2 sr-only"
            />
            <InputCheckboxIcon :checked="option.visible" />
            <span class="block hover:cursor-grab truncate max-w-64">
              {{ labelOf(option) }}
            </span>
          </InputLabel>
          <BaseIcon name="equal" class="ml-auto text-border" :width="24" />
        </div>
      </UseSortable>
    </div>
    <template #header>
      <div />
    </template>
    <template #footer>
      <div class="flex gap-2 justify-start py-5 h-sidebar-footer items-center">
        <Button type="primary" size="medium" label="Save" @click="handleSave" />
        <Button
          type="secondary"
          size="medium"
          label="Cancel"
          @click="handleCancel"
        />
      </div>
    </template>
  </Modal>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import type { TableColumn } from "../../../../types/types";
import BaseIcon from "../../BaseIcon.vue";
import Modal from "../../Modal.vue";
import InputSelect from "../../input/Select.vue";
import InputLabel from "../../input/Label.vue";
import InputCheckboxIcon from "../../input/CheckboxIcon.vue";
import Checkbox from "../../input/Checkbox.vue";
import Button from "../../Button.vue";
import { UseSortable } from "@vueuse/integrations/useSortable/component";

const SORT_METHODS = ["Default", "Ascending", "Descending", "Custom"] as const;
type SortMethod = (typeof SORT_METHODS)[number];

const props = defineProps<{
  columns: TableColumn[];
  tableId?: string;
}>();

const emits = defineEmits<{
  (event: "update:columns", columns: TableColumn[]): void;
}>();

const showModal = ref(false);

const columnsInColumnsSelectModal = ref<TableColumn[]>([]);
const selectedSortMethod = ref<SortMethod>("Default");

const visibleColumnCount = computed(
  () =>
    columnsInColumnsSelectModal.value.filter(({ visible }) => visible).length
);
const allColumnsSelected = computed(
  () =>
    columnsInColumnsSelectModal.value.length > 0 &&
    visibleColumnCount.value === columnsInColumnsSelectModal.value.length
);
const someColumnsSelected = computed(
  () =>
    visibleColumnCount.value > 0 &&
    visibleColumnCount.value < columnsInColumnsSelectModal.value.length
);

defineExpose({ open });

function open() {
  initializeColumns();
  showModal.value = true;
}

function initializeColumns() {
  columnsInColumnsSelectModal.value = props.columns.map((item) => ({
    ...item,
  }));
  selectedSortMethod.value = sortMethodOf(columnsInColumnsSelectModal.value);
}

function labelOf({ column }: TableColumn): string {
  return column.label || column.id;
}

function isSortMethod(value: unknown): value is SortMethod {
  return SORT_METHODS.some((method) => method === value);
}

function sortMethodOf(columns: TableColumn[]): SortMethod {
  const ids = (list: TableColumn[]) =>
    list.map(({ column }) => column.id).join();
  return (
    SORT_METHODS.find(
      (method) => ids(orderColumns(method, columns)) === ids(columns)
    ) ?? "Custom"
  );
}

function orderColumns(
  method: SortMethod,
  columns: TableColumn[]
): TableColumn[] {
  switch (method) {
    case "Default":
      return [...columns].sort(
        (a, b) => (a.column.position ?? 0) - (b.column.position ?? 0)
      );
    case "Ascending":
      return [...columns].sort((a, b) => labelOf(a).localeCompare(labelOf(b)));
    case "Descending":
      return orderColumns("Ascending", columns).reverse();
    case "Custom":
      return columns;
  }
}

function startOrderEvent() {
  selectedSortMethod.value = "Custom";
}

function handleCancel() {
  showModal.value = false;
}

function handleSave() {
  emits("update:columns", columnsInColumnsSelectModal.value);
  showModal.value = false;
}

function resetToDefault() {
  columnsInColumnsSelectModal.value = orderColumns(
    "Default",
    columnsInColumnsSelectModal.value
  ).map((column) => ({ ...column, visible: true }));
  selectedSortMethod.value = "Default";
}

function toggleAllColumns(selected: unknown) {
  const visible = selected === true;
  columnsInColumnsSelectModal.value = columnsInColumnsSelectModal.value.map(
    (column) => ({ ...column, visible })
  );
}

function handleSortMethodChanged(value: unknown) {
  if (!isSortMethod(value)) {
    return;
  }
  selectedSortMethod.value = value;
  columnsInColumnsSelectModal.value = orderColumns(
    value,
    columnsInColumnsSelectModal.value
  );
}
</script>
