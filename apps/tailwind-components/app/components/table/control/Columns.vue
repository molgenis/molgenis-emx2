<template>
  <Button
    type="outline"
    icon="columns"
    label="Columns"
    :responsive-label="true"
    @click="showModal = true"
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
        v-model="selectedSortMethod"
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
import type { ColumnMetadata } from "../../../../../metadata-utils/src/types";
import { sortColumns } from "../../../utils/sortColumns";
import BaseIcon from "../../BaseIcon.vue";
import Modal from "../../Modal.vue";
import InputSelect from "../../input/Select.vue";
import InputLabel from "../../input/Label.vue";
import InputCheckboxIcon from "../../input/CheckboxIcon.vue";
import Button from "../../Button.vue";
import { UseSortable } from "@vueuse/integrations/useSortable/component";

const SORTING_METHODS = ["Default", "Ascending", "Descending", "Custom"];

const props = defineProps<{
  columns: ColumnMetadata[];
  tableId?: string;
}>();

const emits = defineEmits<{
  (event: "update:columns", columns: ColumnMetadata[]): void;
}>();

const showModal = ref(false);

defineExpose({
  open: () => {
    showModal.value = true;
  },
});
const columnsInColumnsSelectModal = ref<IColumnConfig[]>([]);
const sortMethods = ref<string[]>(SORTING_METHODS);
const selectedSortMethod = ref<string>("Default");

watch(() => props.columns, initializeColumns, { immediate: true });

function initializeColumns() {
  columnsInColumnsSelectModal.value = props.columns.map(columnToColumnConfig);
}

function indexColumns(columns: IColumnConfig[]) {
  return columns.map((column, index) => {
    column.position = index;
    return column;
  });
}

function startOrderEvent() {
  selectedSortMethod.value = "Custom";
}

function handleCancel() {
  columnsInColumnsSelectModal.value = sortColumns(
    indexColumns(props.columns.map(columnToColumnConfig))
  );
  showModal.value = false;
}

function handleSave() {
  if (selectedSortMethod.value === "Custom") {
    columnsInColumnsSelectModal.value = indexColumns(
      columnsInColumnsSelectModal.value
    );
  }

  const updated = props.columns.map((column: ColumnMetadata) => {
    const columnConfig = columnsInColumnsSelectModal.value.find(
      (col) => col.id === column.id
    );
    if (columnConfig) {
      const newColumn = { ...column };
      newColumn.position = columnConfig.position;
      newColumn.visible = columnConfig.visible ? "true" : "false";
      return newColumn;
    } else {
      return column;
    }
  });

  updated.sort((a, b) => (a.position ?? 0) - (b.position ?? 0));
  const visibleSortedColumns = updated.filter((col) => col.visible !== "false");
  emits("update:columns", visibleSortedColumns);
  showModal.value = false;
}

function columnToColumnConfig(column: ColumnMetadata): IColumnConfig {
  return {
    id: column.id,
    label: column.label || column.id,
    position: column.position ?? 0,
    visible: column.visible === "false" ? false : true,
  };
}

function resetToDefault() {
  columnsInColumnsSelectModal.value = indexColumns(
    sortColumns(props.columns.map(columnToColumnConfig))
  );
  selectedSortMethod.value = "Default";
}

function handleSortMethodChanged(event: Event) {
  const target = event.target as HTMLSelectElement;
  selectedSortMethod.value = target.value;
  switch (target.value) {
    case "Ascending":
      columnsInColumnsSelectModal.value = indexColumns(
        columnsInColumnsSelectModal.value.sort((a, b) =>
          a.label.localeCompare(b.label)
        )
      );
      break;
    case "Descending":
      columnsInColumnsSelectModal.value = indexColumns(
        columnsInColumnsSelectModal.value
          .sort((a, b) => a.label.localeCompare(b.label))
          .reverse()
      );
      break;
    case "Default":
      resetToDefault();
      break;
  }
}

interface IColumnConfig {
  id: string;
  label: string;
  position: number;
  visible: boolean;
}
</script>
