<template>
  <TableInteractive
    v-if="tableMetadata"
    :features="{
      showSearch: !hideSearch,
      showFilters: enableFilters && !!filters,
      showStickyHeader: !!useStickyHeader,
      showDraftColumn: showDraftColumn,
      showRolesColumn: showRolesColumn,
    }"
    :filters="filters"
    :permissions="{
      canUpdate: canUpdate,
      canDelete: canDelete,
      canInsert: canInsert,
      canModifySelection: hasRightsToModifySelectedRows,
      isRowLevel: isRowLevel,
    }"
    :rows="rows || []"
    :rowCount="data?.count || 0"
    :searchPlaceholder="`Search ${tableId}`"
    :settings="settings"
    :selectedRows="selectedRows"
    :sortedVisibleColumns="sortedVisibleColumns"
    :tableMetadata="tableMetadata"
    :highlightedRowId="highlightedRowId"
    @update:settings="handleUpdateSettings"
    @rowAction="handleRowAction"
    @toggleRowSelection="handleToggleRowSelection"
    @cellClicked="handleCellClicked"
  >
    <template #buttons>
      <div class="flex gap-[10px]">
        <Button
          v-if="canInsert"
          type="primary"
          size="medium"
          icon="add-circle"
          @click="onAddRowClicked"
        >
          Add {{ tableId }}
        </Button>

        <TableControlColumns
          :columns="sortedColumns"
          @update:columns="handleColumnsUpdate"
        />

        <Download
          :schemaId="schemaId"
          :tableId="tableId"
          :filters="filters"
          :columns="defaultSortedColumns"
          :visibleColumns="sortedVisibleColumns"
          :selectedRowKeys="[...selectedRows.values()]"
        />

        <Truncate
          v-if="canDelete"
          v-slot="{ showConfirmationModal }"
          :metadata="tableMetadata"
          @update:truncated="afterRowDeleted"
        >
          <Button
            type="outline"
            size="medium"
            @click="showConfirmationModal"
            :disabled="!rows.length"
          >
            Truncate
          </Button>
        </Truncate>
      </div>
    </template>

    <template #row-action="{ row }">
      <div
        class="absolute left-full top-0 bottom-px flex flex-row text-table-row bg-inherit group-hover:bg-hover invisible group-hover:visible border-none items-center justify-start flex-nowrap gap-1"
      >
        <Button
          v-if="canDeleteRow(row)"
          :id="`delete-button-${row._rowIdString}`"
          :icon-only="true"
          type="inline"
          icon="trash"
          label="delete"
          @click="onShowDeleteModal(row)"
          :aria-controls="`table-emx2-${schemaId}-${tableId}-modal-delete`"
          aria-haspopup="dialog"
          :aria-expanded="showDeleteModal"
        >
          {{ row._rowIdString }}
        </Button>
        <Button
          v-if="canEditRow(row)"
          :id="`edit-button-${row._rowIdString}`"
          :icon-only="true"
          type="inline"
          icon="edit"
          label="edit"
          @click="onShowEditModal(row)"
          :aria-controls="`table-emx2-${schemaId}-${tableId}-modal-edit`"
          aria-haspopup="dialog"
          :aria-expanded="showEditModal"
        >
          {{ row._rowIdString }}
        </Button>
        <Button
          v-if="canCloneRow(row)"
          :id="`copy-button-${row._rowIdString}`"
          :icon-only="true"
          type="inline"
          icon="copy"
          label="copy"
          @click="onShowEditModal(row, true)"
          :aria-controls="`table-emx2-${schemaId}-${tableId}-modal-copy`"
          aria-haspopup="dialog"
          :aria-expanded="showEditModal"
        >
          {{ row._rowIdString }}
        </Button>
        <slot name="additional-row-actions" :row="row" />
      </div>
    </template>
  </TableInteractive>

  <div v-else class="flex justify-center items-center h-96">
    <p class="text-table-row">Loading table...</p>
  </div>

  <CellDetailModal
    v-if="cellDetailPayload"
    :payload="cellDetailPayload"
    :schemaId="schemaId"
    v-model:showModal="showModal"
    @update:cellDetailPayload="cellDetailPayload = $event"
  />

  <DeleteModal
    v-if="data?.tableMetadata && rowDataForModal"
    :showButton="false"
    :schemaId="schemaId"
    :metadata="data.tableMetadata"
    :formValues="rowDataForModal"
    v-model:visible="showDeleteModal"
    @update:deleted="afterRowDeleted"
  />

  <DeleteRows
    v-if="data?.tableMetadata && showDeleteMultipleModal"
    :schemaId="props.schemaId"
    :metadata="data.tableMetadata"
    :keys="new Set(selectedRows.values())"
    v-model:visible="showDeleteMultipleModal"
    @update:deleted="afterRowDeleted"
  />

  <EditModal
    v-if="data?.tableMetadata && showEditModal"
    :key="`edit-modal-${rowDataForModal?._rowIdString}`"
    :showButton="false"
    :schemaId="schemaId"
    :metadata="data.tableMetadata"
    :formValues="rowDataForModal"
    :isInsert="isCopy"
    v-model:visible="showEditModal"
    @update:cancelled="afterClose"
    @update:addedFormValues="onRowAdded"
    @update:updatedFormValues="onRowUpdated"
  >
    <template #header-controls="{ formValues }">
      <EditModalHeader
        v-if="formValues"
        :formValues="formValues"
        :isInsert="isCopy"
        :tableId="tableId"
        :schemaId="schemaId"
      />
    </template>
  </EditModal>

  <EditModal
    v-if="data?.tableMetadata && showAddModal"
    :key="`add-modal-${tableId}`"
    :showButton="false"
    :schemaId="schemaId"
    :metadata="data.tableMetadata"
    :isInsert="true"
    v-model:visible="showAddModal"
    @update:cancelled="afterClose"
    @update:addedFormValues="onRowAdded"
    @update:updatedFormValues="onRowUpdated"
  >
    <template #header-controls="{ formValues }">
      <EditModalHeader
        v-if="formValues"
        :formValues="formValues"
        :isInsert="isCopy"
        :tableId="tableId"
        :schemaId="schemaId"
      />
    </template>
  </EditModal>
</template>

<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from "vue";
import type {
  IColumn,
  IRow,
  ITableMetaData,
  TableRow,
} from "../../../../metadata-utils/src/types";
import type { cellPayload, ITableSettings } from "../../../types/types";
import { sortColumns } from "../../utils/sortColumns";

import fetchTableData, {
  type ITableDataResponse,
} from "../../composables/fetchTableData";
import fetchTableMetadata from "../../composables/fetchTableMetadata";
import { fetchRowIndex } from "../../composables/fetchRowIndex";
import { buildTableOrderBy } from "../../utils/buildTableOrderBy";
import { getPrimaryKey } from "../../utils/getPrimaryKey";
import { rowMatchesUserRole } from "../../utils/rowMatchesUserRole";

import type { IGraphQLFilter, UseFilters } from "../../../types/filters";
import { useFilters } from "../../composables/useFilters";

import DeleteModal from "../form/DeleteModal.vue";
import EditModal from "../form/EditModal.vue";

import { useAsyncData } from "nuxt/app";
import { useSession } from "../../composables/useSession";
import constants from "../../utils/constants";
import Button from "../Button.vue";
import EditModalHeader from "../form/EditModalHeader.vue";
import CellDetailModal from "./cellDetail/CellDetailModal.vue";
import TableControlColumns from "./control/Columns.vue";
import DeleteRows from "./control/DeleteRows.vue";
import Download from "./control/Download.vue";
import Truncate from "./control/Truncate.vue";

const props = withDefaults(
  defineProps<{
    schemaId: string;
    tableId: string;
    canInsert?: boolean;
    canUpdate?: boolean;
    canDelete?: boolean;
    isRowLevel?: boolean;
    userRoles?: string[];
    filter?: IGraphQLFilter;
    hideSearch?: boolean;
    enableFilters?: boolean;
    useStickyHeader?: boolean;
  }>(),
  {
    canInsert: () => false,
    canUpdate: () => false,
    canDelete: () => false,
    isRowLevel: () => false,
    userRoles: () => [],
    filter: () => ({}),
    hideSearch: false,
    enableFilters: true,
    useStickyHeader: () => true,
  }
);

const emit = defineEmits<{
  (e: "view-details", payload: TableRow): void;
}>();

const showAddModal = ref<boolean>(false);
const showEditModal = ref<boolean>(false);
const showDeleteModal = ref<boolean>(false);
const showDeleteMultipleModal = ref<boolean>(false);
const rowDataForModal = ref<IRow>();
const showModal = ref(false);
const isCopy = ref(false);

const cellDetailPayload = ref<cellPayload>();
const HIGHLIGHT_DURATION_MS = 5000;
// row id (_rowIdString) of the last row saved in the add or edit modal, while the modal is open
const lastSavedRowId = ref<string | null>(null);
// set when the saved row cannot be located, see onRowAdded
let savedRowUnknown = false;
const highlightedRowId = ref<string | null>(null);
let highlightTimer: ReturnType<typeof setTimeout> | undefined;
const selectedRows = ref<Map<string, IRow>>(new Map());

const tableMetadata = computed<ITableMetaData | null>(
  () => data.value?.tableMetadata ?? null
);

const settings = defineModel<ITableSettings>("settings", {
  required: false,
  default: () => ({
    page: 1,
    pageSize: constants.PAGE_SIZE_DEFAULT,
    orderby: { column: "", direction: "ASC" },
    search: "",
  }),
});

const { showRolesForTable } = await useSession(props.schemaId);

const fetchSettingsKey = computed(() =>
  JSON.stringify({
    page: settings.value.page,
    pageSize: settings.value.pageSize,
    orderby: settings.value.orderby,
    search: settings.value.search,
  })
);

const { data, refresh } = useAsyncData(
  `tableEMX2-${props.schemaId}-${props.tableId}`,
  async () => {
    const tableMetadata = await fetchTableMetadata(
      props.schemaId,
      props.tableId
    );
    const tableData: ITableDataResponse = await fetchTableData(
      props.schemaId,
      props.tableId,
      {
        limit: settings.value.pageSize,
        offset: (settings.value.page - 1) * settings.value.pageSize,
        orderby: buildTableOrderBy(tableMetadata, settings.value.orderby),
        searchTerms: settings.value.search,
        filter: effectiveFilter.value,
      }
    ).catch(() => {
      return { rows: [], count: 0 };
    });

    const rows: TableRow[] = await addIdentifiersToRows(tableData.rows || []);

    return {
      tableMetadata,
      rows,
      count: tableData.count,
    };
  },
  { watch: [fetchSettingsKey] }
);

const columns = computed<IColumn[]>(
  () =>
    tableMetadata.value?.columns.filter(
      (column: IColumn) =>
        !column.id.startsWith("mg") &&
        !["HEADING", "SECTION"].includes(column.columnType)
    ) ?? []
);

// all columns in backend order, i.e. what a download without column selection gives
const defaultSortedColumns = computed<IColumn[]>(() =>
  sortColumns([...columns.value])
);

const sortedColumns = computed<IColumn[]>(() => {
  const backEndSortedColumns = [...defaultSortedColumns.value];
  const visibleIds = settings.value.orderedVisibleColumnsIds;

  if (visibleIds?.length) {
    // mark hidden columns, so the column selection reflects the current table
    return backEndSortedColumns
      .sort((a, b) => visibleIds.indexOf(a.id) - visibleIds.indexOf(b.id))
      .map((column) =>
        visibleIds.includes(column.id)
          ? column
          : { ...column, visible: "false" }
      );
  }

  return backEndSortedColumns;
});

const sortedVisibleColumns = computed<IColumn[]>(() => {
  if (!settings.value.orderedVisibleColumnsIds) {
    return sortedColumns.value;
  } else {
    return sortedColumns.value.filter(
      (col) => settings.value.orderedVisibleColumnsIds?.indexOf(col.id) !== -1
    );
  }
});

const filters: UseFilters | null = props.enableFilters
  ? useFilters(columns, {
      urlSync: true,
      schemaId: props.schemaId,
      tableId: props.tableId,
    })
  : null;

if (filters) {
  watch(
    () => filters.searchValue.value,
    (value) => {
      settings.value.search = value ?? "";
      settings.value.page = 1;
    }
  );
}

const searchValue = computed({
  get: () =>
    props.enableFilters && filters
      ? filters.searchValue.value
      : settings.value.search,
  set: (val: string) => {
    if (props.enableFilters && filters) {
      filters.setSearch(val);
    } else {
      handleSearchRequest(val);
    }
  },
});

const effectiveFilter = computed(() =>
  filters ? filters.gqlFilter.value : props.filter
);

async function addIdentifiersToRows(rows: IRow[]): Promise<TableRow[]> {
  return await Promise.all(
    rows.map(async (row) => {
      const primaryKey = await getPrimaryKey(
        row,
        props.tableId,
        props.schemaId
      );
      return {
        ...row,
        _rowId: primaryKey,
        _rowIdString: JSON.stringify(primaryKey),
      };
    })
  );
}

function mayModifyRow(row: IRow): boolean {
  return !props.isRowLevel || rowMatchesUserRole(row, props.userRoles);
}

function canEditRow(row: IRow): boolean {
  return props.canUpdate && mayModifyRow(row);
}

function canCloneRow(row: IRow): boolean {
  return props.canInsert && mayModifyRow(row);
}

function canDeleteRow(row: IRow): boolean {
  return props.canDelete && mayModifyRow(row);
}

const rows = computed((): TableRow[] => data.value?.rows ?? []);

const showDraftColumn = computed(() =>
  rows.value.some((row: TableRow) => row?.mg_draft === true)
);

const showRolesColumn = computed(() => {
  return (
    showRolesForTable(props.tableId) &&
    rows.value.some((row: TableRow) => row.mg_roles?.length)
  );
});

watch(
  () => effectiveFilter.value,
  () => {
    settings.value.page = 1;
    refresh();
  },
  { deep: true }
);

const hasRightsToModifySelectedRows = computed(
  () =>
    !props.isRowLevel ||
    rows.value
      .filter((row) => selectedRows.value.has(row._rowIdString))
      .every((row) => rowMatchesUserRole(row, props.userRoles))
);

function handleColumnsUpdate(newColumns: IColumn[]) {
  settings.value.orderedVisibleColumnsIds = newColumns.map((col) => col.id);
}

function handleToggleRowSelection(row: TableRow) {
  if (selectedRows.value.has(row._rowIdString)) {
    selectedRows.value.delete(row._rowIdString);
  } else {
    selectedRows.value.set(row._rowIdString, row._rowId);
  }
}

function handleRowAction(payload: { action: string }) {
  if ("action" in payload) {
    const action = payload.action;
    const singleRowSelected =
      selectedRows.value.size === 1
        ? rows.value.find((row) => selectedRows.value.has(row._rowIdString))
        : null;
    switch (action) {
      case "delete-selection":
        if (singleRowSelected) {
          onShowDeleteModal(singleRowSelected);
        } else if (selectedRows.value.size > 1) {
          showDeleteMultipleModal.value = true;
        }
        break;
      case "edit-selection":
        if (singleRowSelected) {
          onShowEditModal(singleRowSelected);
        }
        break;
      case "view-details":
        if (singleRowSelected) {
          emit("view-details", singleRowSelected);
        }
        break;
      case "select-all-on-page":
        rows.value.forEach((row) => {
          selectedRows.value.set(row._rowIdString, row._rowId);
        });
        break;
      case "select-none":
        selectedRows.value.clear();
        break;
      case "select-drafts":
        selectedRows.value.clear();
        rows.value.forEach((row) => {
          if (row.mg_draft === true) {
            selectedRows.value.set(row._rowIdString, row._rowId);
          }
        });
        break;
    }
  }
}

function handleSearchRequest(search: string) {
  settings.value.search = search;
  settings.value.page = 1;
}

function handleCellClicked(payload: cellPayload) {
  cellDetailPayload.value = payload;
  showModal.value = true;
}

function onShowDeleteModal(row: TableRow) {
  rowDataForModal.value = row;
  showDeleteModal.value = true;
}

function onShowEditModal(row: TableRow, isCopyMode = false) {
  const clone: IRow = structuredClone(row);
  delete clone._rowId;
  delete clone._rowIdString;
  if (isCopyMode) {
    data.value?.tableMetadata?.columns.forEach((column: IColumn) => {
      if (column.key === 1) {
        delete clone[column.id];
      }
    });
  }
  rowDataForModal.value = clone;
  isCopy.value = isCopyMode;
  resetSavedRow();
  showEditModal.value = true;
}

function onAddRowClicked() {
  resetSavedRow();
  showAddModal.value = true;
}

function resetSavedRow() {
  lastSavedRowId.value = null;
  savedRowUnknown = false;
}

async function onRowAdded(formValues: IRow) {
  // The insert mutation does not return the generated AUTO_ID value, and the form values
  // do not hold it reliably after an insert. Don't guess, so no wrong row is highlighted.
  const hasAutoIdKey = tableMetadata.value?.columns.some(
    (column) => column.key === 1 && column.columnType === "AUTO_ID"
  );
  if (hasAutoIdKey) {
    lastSavedRowId.value = null;
    savedRowUnknown = true;
    return;
  }
  await rememberSavedRow(formValues);
}

async function onRowUpdated(formValues: IRow) {
  if (!savedRowUnknown) {
    await rememberSavedRow(formValues);
  }
}

async function rememberSavedRow(formValues: IRow) {
  const primaryKey = await getPrimaryKey(
    formValues,
    props.tableId,
    props.schemaId
  );
  lastSavedRowId.value = JSON.stringify(primaryKey);
}

async function afterClose() {
  const savedRowId = lastSavedRowId.value;
  resetSavedRow();
  if (savedRowId) {
    await showRow(savedRowId);
  } else {
    await refresh();
  }
}

/**
 * Go to the page that contains the row, using the current sort, filters and search, and
 * highlight the row. If the row is not in the current result (e.g. hidden by a filter), the
 * table is only refreshed.
 */
async function showRow(rowIdString: string) {
  const viewBefore = currentView();
  let index = -1;
  if (tableMetadata.value) {
    try {
      index = await fetchRowIndex(
        props.schemaId,
        tableMetadata.value,
        rowIdString,
        {
          orderby: buildTableOrderBy(
            tableMetadata.value,
            settings.value.orderby
          ),
          filter: effectiveFilter.value,
          search: settings.value.search,
        }
      );
    } catch (error) {
      console.error("Could not find the position of the saved row", error);
    }
  }

  if (currentView() !== viewBefore) {
    // the user changed the view while the row was looked up, that change already refreshes
    return;
  }

  if (index >= 0) {
    const page = Math.floor(index / settings.value.pageSize) + 1;
    if (page !== settings.value.page) {
      settings.value = { ...settings.value, page };
      // wait for the parent to pass back the updated settings before fetching
      await nextTick();
    }
  }
  await refresh();
  if (index >= 0) {
    highlightRow(rowIdString);
  }
}

// the settings that decide which rows are on which page
function currentView() {
  return JSON.stringify([
    settings.value.orderby,
    settings.value.pageSize,
    settings.value.search,
    effectiveFilter.value,
  ]);
}

function highlightRow(rowIdString: string) {
  clearTimeout(highlightTimer);
  highlightedRowId.value = rowIdString;
  highlightTimer = setTimeout(() => {
    highlightedRowId.value = null;
  }, HIGHLIGHT_DURATION_MS);
}

onUnmounted(() => clearTimeout(highlightTimer));

async function afterRowDeleted() {
  // maybe notify user, and do more stuff
  await refresh();
}

function handleUpdateSettings(newSettings: ITableSettings) {
  settings.value = newSettings;
  searchValue.value = newSettings.search || "";
}
</script>
