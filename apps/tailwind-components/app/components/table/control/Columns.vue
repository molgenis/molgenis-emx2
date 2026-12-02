<template>
  <Button
    type="outline"
    icon="columns"
    @click="showModal = true"
    class="h-50px"
  >
    Columns
  </Button>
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
        :options="sortMethods"
        @change="handleSortMethodChanged"
      />

      <UseSortable
        v-model="columnsInColumnsSelectModal"
        @start="startOrderEvent"
        :options="{ animation: 150 }"
      >
        <div
          class="flex flex-row hover:cursor-grab"
          v-for="option in columnsInColumnsSelectModal"
          :key="option.id"
        >
          <InputLabel
            :for="`column-checkbox-group-${option.label}`"
            class="group flex justify-start items-center relative text-title-contrast"
          >
            <input
              type="checkbox"
              :id="`column-checkbox-group-${option.label}`"
              :value="option.visible"
              v-model="option.visible"
              class="ml-4 mt-2 sr-only"
            />
            <InputCheckboxIcon :checked="option.visible" />
            <span class="block hover:cursor-grab truncate max-w-64">
              {{ option.label }}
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
import { ref, watch } from "vue";
import type { IColumn } from "../../../../../metadata-utils/src/types";
import type { IColumnOrderItem } from "../../../../types/types";
import { sortColumns } from "../../../utils/sortColumns";
import BaseIcon from "../../BaseIcon.vue";
import Modal from "../../Modal.vue";
import InputSelect from "../../input/Select.vue";
import InputLabel from "../../input/Label.vue";
import InputCheckboxIcon from "../../input/CheckboxIcon.vue";
import Button from "../../Button.vue";
import { UseSortable } from "@vueuse/integrations/useSortable/component";

const SORTING_METHODS = [
  "Default",
  "Ascending",
  "Descending",
  "Custom",
] as const;
type SortMethod = (typeof SORTING_METHODS)[number];

const props = defineProps<{
  columns: IColumn[];
  columnOrder: IColumnOrderItem[];
  tableId?: string;
}>();

const emits = defineEmits<{
  (event: "update:columnOrder", columnOrder: IColumnOrderItem[]): void;
}>();

const showModal = ref(false);
const columnsInColumnsSelectModal = ref<IColumnConfig[]>([]);
const sortMethods = ref<SortMethod[]>([...SORTING_METHODS]);
const selectedSortMethod = ref<SortMethod>("Default");

watch(() => [props.columns, props.columnOrder], initializeColumns, {
  immediate: true,
});

function initializeColumns() {
  columnsInColumnsSelectModal.value = props.columnOrder.flatMap(
    ({ id, visible }) =>
      props.columns
        .filter((column) => column.id === id)
        .map((column) => ({
          id,
          label: column.label || column.id,
          position: column.position ?? 0,
          visible,
        }))
  );
  selectedSortMethod.value = sortMethodOf(columnsInColumnsSelectModal.value);
}

function isSortMethod(value: unknown): value is SortMethod {
  return SORTING_METHODS.includes(value as SortMethod);
}

function sortMethodOf(columns: IColumnConfig[]): SortMethod {
  const ids = (list: IColumnConfig[]) => list.map((column) => column.id).join();
  return (
    SORTING_METHODS.find(
      (method) => ids(orderColumns(method, columns)) === ids(columns)
    ) ?? "Custom"
  );
}

function orderColumns(
  method: SortMethod,
  columns: IColumnConfig[]
): IColumnConfig[] {
  switch (method) {
    case "Default":
      return sortColumns([...columns]);
    case "Ascending":
      return [...columns].sort((a, b) => a.label.localeCompare(b.label));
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
  initializeColumns();
  showModal.value = false;
}

function handleSave() {
  emits(
    "update:columnOrder",
    columnsInColumnsSelectModal.value.map(({ id, visible }) => ({
      id,
      visible,
    }))
  );
  showModal.value = false;
}

function resetToDefault() {
  columnsInColumnsSelectModal.value = orderColumns(
    "Default",
    columnsInColumnsSelectModal.value
  ).map((column) => ({ ...column, visible: true }));
  selectedSortMethod.value = "Default";
}

function handleSortMethodChanged(event: Event) {
  const method = (event.target as HTMLSelectElement).value;
  if (!isSortMethod(method)) return;
  selectedSortMethod.value = method;
  columnsInColumnsSelectModal.value = orderColumns(
    method,
    columnsInColumnsSelectModal.value
  );
}

interface IColumnConfig {
  id: string;
  label: string;
  position: number;
  visible: boolean;
}
</script>
