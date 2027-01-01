<script setup lang="ts">
import { ref, watch, useTemplateRef } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import SideModal from "../SideModal.vue";
import Button from "../Button.vue";
import FieldsTree from "../fields/FieldsTree.vue";
import { computeDefaultFilters } from "../../utils/filterUtils";
import { loadFilterFields } from "../../utils/filterFields";
import type { NestedColumnMeta } from "../../../types/filters";

const props = defineProps<{
  modelValue: boolean;
  columns: IColumn[];
  visibleFilterIds: Set<string>;
  schemaId: string;
  tableId: string;
}>();

const emit = defineEmits<{
  "update:modelValue": [value: boolean];
  apply: [selectedIds: Set<string>, nestedMeta: Map<string, NestedColumnMeta>];
  cancel: [];
  reset: [];
}>();

const localSelection = ref<Set<string>>(new Set());
const fields = useTemplateRef<InstanceType<typeof FieldsTree>>("fields");

watch(
  () => props.modelValue,
  (isOpen) => {
    if (isOpen) localSelection.value = new Set(props.visibleFilterIds);
  },
  { immediate: true }
);

const load = (trail: IColumn[]) =>
  loadFilterFields(props.schemaId, props.tableId, props.columns, trail);

const loadedNodes = () => fields.value?.loadedNodes() ?? [];

function selectAll() {
  localSelection.value = new Set(
    loadedNodes()
      .filter((node) => node.selectable ?? node.kind === "column")
      .map((node) => node.dimension.value)
  );
}

function clearSelection() {
  localSelection.value = new Set();
}

function buildNestedMeta(): Map<string, NestedColumnMeta> {
  const nodeById = new Map(
    loadedNodes().map((node) => [node.dimension.value, node])
  );
  const entries: [string, NestedColumnMeta][] = [];
  for (const id of localSelection.value) {
    const node = nodeById.get(id);
    if (!id.includes(".") || !node) continue;
    const column = node.dimension.columns.at(-1)!;
    entries.push([
      id,
      {
        labelParts: node.dimension.columns.map((entry) => entry.label),
        columnType: column.columnType,
        refTableId: column.refTableId,
        refSchemaId: column.refSchemaId ?? null,
        allowedValues: column.allowedValues,
      },
    ]);
  }
  return new Map(entries);
}

function applyAndClose() {
  emit("apply", new Set(localSelection.value), buildNestedMeta());
  emit("update:modelValue", false);
}

function cancelAndClose() {
  emit("cancel");
  emit("update:modelValue", false);
}

function resetToDefaults() {
  localSelection.value = new Set(computeDefaultFilters(props.columns));
  emit("reset");
  emit("update:modelValue", false);
}

function updateVisibility(value: boolean) {
  emit("update:modelValue", value);
}
</script>

<template>
  <SideModal
    :show="modelValue"
    :fullScreen="false"
    type="light"
    @close="modelValue && updateVisibility(false)"
  >
    <section aria-label="Customize filters" class="flex flex-col gap-3 p-6">
      <h2 class="pr-10 font-display text-heading-xl text-record-heading">
        Customize filters
      </h2>
      <menu class="flex items-center gap-2">
        <Button type="text" size="small" icon="checklist" @click="selectAll">
          Select all
        </Button>
        <Button type="text" size="small" icon="trash" @click="clearSelection">
          Clear
        </Button>
        <Button
          type="text"
          size="small"
          icon="restart-alt"
          @click="resetToDefaults"
        >
          Reset
        </Button>
      </menu>
      <FieldsTree
        ref="fields"
        v-model="localSelection"
        rowAction="select"
        :rootLabel="tableId"
        :load="load"
      />
    </section>
    <template #footer>
      <div class="flex w-full items-center justify-end gap-2">
        <Button type="secondary" size="medium" @click="cancelAndClose">
          Cancel
        </Button>
        <Button type="primary" size="medium" @click="applyAndClose">
          Apply
        </Button>
      </div>
    </template>
  </SideModal>
</template>
