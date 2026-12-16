<script setup lang="ts">
import { computed, ref, watch } from "vue";
import type {
  columnValue,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import fetchRowData from "../../../composables/fetchRowData";
import { visibleColumns } from "../../../utils/visibleColumns";
import Button from "../../Button.vue";
import DisplayRecord from "../../display/Record.vue";
import Modal from "../../Modal.vue";

const props = defineProps<{
  schemaId: string;
  metadata: ITableMetaData;
  rowKey: Record<string, columnValue>;
  title: string;
}>();

const visible = defineModel<boolean>("visible", { default: false });

const row = ref<Record<string, columnValue>>();
const errorMessage = ref<string>();

const columns = computed(() => visibleColumns(props.metadata.columns ?? []));

watch(() => props.rowKey, loadRow, { immediate: true });

async function loadRow() {
  row.value = undefined;
  errorMessage.value = undefined;
  try {
    row.value = await fetchRowData(
      props.schemaId,
      props.metadata.id,
      props.rowKey
    );
  } catch {
    errorMessage.value = `The details of ${props.title} could not be loaded. Close this window and try again.`;
  }
}
</script>

<template>
  <Modal v-model:visible="visible" :title="title" :subtitle="metadata.label">
    <div class="px-8 py-6">
      <p v-if="errorMessage" class="text-invalid">{{ errorMessage }}</p>
      <DisplayRecord
        v-else-if="row"
        :columns="columns"
        :row="row"
        :showTableOfContents="false"
      />
    </div>
    <template #footer>
      <menu class="flex items-center justify-end h-modal-footer">
        <Button type="secondary" @click="visible = false">Close</Button>
      </menu>
    </template>
  </Modal>
</template>
