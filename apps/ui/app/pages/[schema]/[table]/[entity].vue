<script setup lang="ts">
import {
  assertString,
  toStringValue,
} from "../../../../../tailwind-components/app/utils/typeUtils";
import { createError, showError, useAsyncData } from "#app";
import { useRoute, useRouter } from "#app/composables/router";
import { computed, ref, useId, watch } from "vue";
import type { IColumn, IRow } from "../../../../../metadata-utils/src/types";
import BreadCrumbs from "../../../../../tailwind-components/app/components/BreadCrumbs.vue";
import Button from "../../../../../tailwind-components/app/components/Button.vue";
import DisplayRecord from "../../../../../tailwind-components/app/components/display/Record.vue";
import DeleteModal from "../../../../../tailwind-components/app/components/form/DeleteModal.vue";
import EditModal from "../../../../../tailwind-components/app/components/form/EditModal.vue";
import InputSearch from "../../../../../tailwind-components/app/components/input/Search.vue";
import PageHeader from "../../../../../tailwind-components/app/components/PageHeader.vue";
import CellDetailModal from "../../../../../tailwind-components/app/components/table/cellDetail/CellDetailModal.vue";
import fetchRowData, {
  RowNotFoundError,
} from "../../../../../tailwind-components/app/composables/fetchRowData";
import fetchTableMetadata from "../../../../../tailwind-components/app/composables/fetchTableMetadata";
import fetchTableWithModules from "../../../../../tailwind-components/app/composables/fetchTableWithModules";
import { columnsOfSelectedModules } from "../../../../../metadata-utils/src/moduleColumns";
import { useSchemaPermissions } from "../../../../../tailwind-components/app/composables/useSchemaPermissions";
import { useSession } from "../../../../../tailwind-components/app/composables/useSession";
import { useTablePermission } from "../../../../../tailwind-components/app/composables/useTablePermission";
import { DATA_NOT_FOUND_ERROR } from "../../../../../tailwind-components/app/utils/constants";
import { fetchErrorToNuxtError } from "../../../../../tailwind-components/app/utils/fetchErrorToNuxtError";
import { parseMgTableclass } from "../../../../../tailwind-components/app/utils/parseMgTableclass";
import { getRowFilter } from "../../../../../tailwind-components/app/utils/getRowFilter";
import { visibleColumns } from "../../../../../tailwind-components/app/utils/visibleColumns";
import { rowMatchesUserRole } from "../../../../../tailwind-components/app/utils/rowMatchesUserRole";
import type { cellPayload } from "../../../../../tailwind-components/types/types";
import Container from "../../../../../tailwind-components/app/components/Container.vue";
import EditModalHeader from "../../../../../tailwind-components/app/components/form/EditModalHeader.vue";

const route = useRoute();
const router = useRouter();
const schemaId = toStringValue(route.params.schema, "schema route parameter");
const tableId = toStringValue(route.params.table, "table route parameter");
const entityId = toStringValue(route.params.entity, "entity route parameter");
const keys = route.query.keys as string | undefined;
let entityKeysObject: IRow = {};

const showModal = ref(false);
const cellDetailPayload = ref<cellPayload>();
const filterValue = ref("");

try {
  if (keys) {
    entityKeysObject = JSON.parse(keys) as IRow;
  }
} catch {
  // If the query parameter is malformed JSON, fall back to an empty object
  entityKeysObject = {};
}
const { isAdmin } = await useSession();
const schemaPermissions = await useSchemaPermissions(schemaId);

async function fetchUrlRow(): Promise<IRow> {
  try {
    return await fetchRowData(schemaId, tableId, entityKeysObject);
  } catch (error) {
    if (error instanceof RowNotFoundError) {
      const message = `Could not find this row in table "${tableId}" of schema "${schemaId}". ${DATA_NOT_FOUND_ERROR}`;
      console.error(message, error);
      throw createError({ status: 404, message });
    }
    throw fetchErrorToNuxtError(
      error,
      `Could not load this row in table "${tableId}" of schema "${schemaId}".`
    );
  }
}

async function fetchRecordData() {
  const urlTable = await fetchTableMetadata(schemaId, tableId);
  const urlRow = await fetchUrlRow();

  function fallbackToUrlTable() {
    return { urlTable, urlRow, recordTable: urlTable, recordRow: urlRow };
  }

  const parsed = parseMgTableclass(urlRow.mg_tableclass);
  if (!parsed || parsed.tableId === tableId) {
    return fallbackToUrlTable();
  }

  try {
    const recordTable = await fetchTableMetadata(
      parsed.schemaId,
      parsed.tableId
    );
    const recordRow = await fetchRowData(
      parsed.schemaId,
      parsed.tableId,
      entityKeysObject
    );
    return { urlTable, urlRow, recordTable, recordRow };
  } catch (error) {
    console.error(
      `Could not load "${parsed.tableId}" for this row, showing "${tableId}" instead.`,
      error
    );
    return fallbackToUrlTable();
  }
}

async function fetchRecordWithColumns() {
  const record = await fetchRecordData();
  const { table, schema } = await fetchTableWithModules(record.recordTable);
  const columns = schema
    ? columnsOfSelectedModules(table.columns, schema, record.recordRow)
    : table.columns;
  return { ...record, columns };
}

// useAsyncData sets data to undefined when a refresh fails, so keep the last good state.
let lastGoodRecordData:
  | Awaited<ReturnType<typeof fetchRecordWithColumns>>
  | undefined;

const {
  data: recordData,
  error: recordError,
  refresh,
} = await useAsyncData(
  `${schemaId}/${tableId}/${keys || JSON.stringify(entityKeysObject)}`,
  fetchRecordWithColumns,
  { default: () => lastGoodRecordData }
);
if (recordError.value) {
  throw createError(recordError.value);
}
watch(
  recordData,
  (value) => {
    if (value) lastGoodRecordData = value;
  },
  { immediate: true }
);
watch(recordError, (error) => {
  if (error) showError(error);
});

const urlTable = computed(() => recordData.value!.urlTable);
const urlRow = computed(() => recordData.value!.urlRow);
const recordTable = computed(() => recordData.value!.recordTable);
const recordRow = computed(() => recordData.value!.recordRow);

const showEditModal = ref(false);
const showDeleteModal = ref(false);

function afterRowDeleted() {
  router.push(`/${schemaId}/${tableId}`);
}
function afterEditClosed() {
  showEditModal.value = false;
  refresh();
}

const { canUpdate, canDelete, isRowLevel, userRoles } = useTablePermission(
  schemaPermissions,
  tableId,
  urlTable.value.tableType
);

const rowIsModifiable = computed(
  () => !isRowLevel.value || rowMatchesUserRole(urlRow.value, userRoles.value)
);

const enableEditing = computed(() => canUpdate.value && rowIsModifiable.value);

const enableDeleting = computed(() => canDelete.value && rowIsModifiable.value);

function handleCellClick(event: cellPayload) {
  cellDetailPayload.value = event;
  showModal.value = true;
}

const recordColumns = computed<IColumn[]>(() =>
  visibleColumns(recordData.value!.columns, {
    term: filterValue.value,
    showMgColumns: isAdmin.value,
  })
);
</script>

<template>
  <Container>
    <PageHeader :title="entityId" align="left">
      <template #prefix>
        <BreadCrumbs
          :align="'left'"
          :crumbs="[
            { label: schemaId, url: `/${schemaId}` },
            { label: urlTable.label, url: `/${schemaId}/${tableId}` },
          ]"
        />
      </template>
    </PageHeader>

    <div class="flex pb-[30px] gap-[10px] justify-between">
      <InputSearch
        class="w-3/5 xl:w-2/5 2xl:w-1/5"
        v-model="filterValue"
        :placeholder="`Filter fields...`"
        id="filter-input"
      />
      <div class="flex gap-[10px]">
        <Button
          type="outline"
          icon="edit"
          @click="showEditModal = true"
          v-if="enableEditing"
          >Edit
        </Button>
        <Button
          type="outline"
          icon="trash"
          @click="showDeleteModal = true"
          v-if="enableDeleting"
        >
          Delete
        </Button>
      </div>
    </div>

    <DisplayRecord
      :schemaId="recordTable.schemaId"
      :tableId="recordTable.id"
      :columns="recordColumns"
      :row="recordRow"
      :rowFilter="getRowFilter(recordTable.columns, entityKeysObject)"
      :titleTemplate="recordTable.rowLabelTemplate"
      :showTableOfContents="true"
      @valueClick="handleCellClick($event)"
    />
  </Container>

  <CellDetailModal
    v-if="cellDetailPayload"
    :payload="cellDetailPayload"
    :schemaId="schemaId"
    v-model:showModal="showModal"
    @update:cellDetailPayload="cellDetailPayload = $event"
  />

  <DeleteModal
    v-if="urlTable && urlRow && showDeleteModal"
    :showButton="false"
    :schemaId="schemaId"
    :metadata="urlTable"
    :formValues="urlRow"
    v-model:visible="showDeleteModal"
    @update:deleted="afterRowDeleted"
    @update:cancelled="showDeleteModal = false"
  />

  <EditModal
    v-if="urlTable && urlRow && showEditModal"
    :key="`edit-modal-${useId()}`"
    :showButton="false"
    :schemaId="schemaId"
    :metadata="urlTable"
    :formValues="urlRow"
    :isInsert="false"
    v-model:visible="showEditModal"
    @update:cancelled="afterEditClosed"
    @update:added="afterEditClosed"
    @update:edited="afterEditClosed"
  >
    <template #header="{ formValues }">
      <EditModalHeader
        v-if="formValues"
        :formValues="formValues"
        :isInsert="false"
        :tableId="tableId"
        :schemaId="schemaId"
      />
    </template>
  </EditModal>
</template>
