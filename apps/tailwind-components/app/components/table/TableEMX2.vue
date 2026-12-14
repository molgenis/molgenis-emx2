<template>
  <Message
    v-if="data?.errorMessage"
    :id="`table-emx2-${schemaId}-${tableId}-error`"
    invalid
    class="mb-4"
  >
    {{ data.errorMessage }}
  </Message>

  <TableInteractive
    v-if="tableMetadata"
    :features="{
      showSearch: !hideSearch,
      showFilters: enableFilters && !!filters,
      showStickyHeader: !!useStickyHeader,
      showDraftColumn: showDraftColumn,
      showRolesColumn: showRolesColumn,
      hasMoreActions: canDelete,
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
    :rowDetailsLink="rowDetailsLink"
    :detailsLinkColumnId="detailsLinkColumnId"
    @update:settings="handleUpdateSettings"
    @rowAction="handleRowAction"
    @toggleRowSelection="handleToggleRowSelection"
    @cellClicked="handleCellClicked"
  >
    <template #buttons>
      <Button
        v-if="canInsert"
        type="primary"
        size="medium"
        icon="add-circle"
        label="Add"
        :responsive-label="true"
        @click="onAddRowClicked"
      />

      <!-- on compact toolbars these move into the "more" menu -->
      <div class="hidden @5xl/toolbar:flex gap-[10px]">
        <TableControlColumns
          ref="columnsControl"
          :columns="orderedColumns"
          @update:columns="handleColumnsUpdate"
        />

        <Download
          ref="downloadControl"
          :schemaId="schemaId"
          :tableId="tableId"
          :filters="filters"
          :columns="defaultSortedColumns"
          :visibleColumns="sortedVisibleColumns"
          :selectedRowKeys="[...selectedRows.values()]"
        />
      </div>

      <Truncate
        v-if="canDelete"
        ref="truncateControl"
        :metadata="tableMetadata"
        :showButton="false"
        @update:truncated="afterRowDeleted"
      />
    </template>

    <template #more-actions="{ hide, isCompact }">
      <template v-if="isCompact">
        <ActionMenuItem
          icon="columns"
          label="Columns"
          @click="
            hide();
            columnsControl?.open();
          "
        />
        <ActionMenuItem
          icon="download"
          label="Download"
          @click="
            hide();
            downloadControl?.open();
          "
        />
      </template>
      <ActionMenuItem
        v-if="canDelete"
        icon="delete-sweep"
        label="Truncate"
        :disabled="!rows.length"
        @click="
          hide();
          truncateControl?.showConfirmationModal();
        "
      />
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
        <slot
          name="additional-row-actions"
          :row="row"
          :hasDetailsLink="!!detailsLinkColumnId"
        />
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
import { computed, ref, useTemplateRef, watch } from "vue";
import type {
  IColumn,
  IRow,
  ITableMetaData,
  TableRow,
} from "../../../../metadata-utils/src/types";
import type {
  cellPayload,
  TableColumn,
  ITableSettings,
} from "../../../types/types";
import { sortColumns } from "../../utils/sortColumns";
import { isRefType } from "../../../../metadata-utils/src/fieldHelpers";

import fetchTableData, {
  type ITableDataResponse,
} from "../../composables/fetchTableData";
import fetchTableMetadata from "../../composables/fetchTableMetadata";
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
import Message from "../Message.vue";
import EditModalHeader from "../form/EditModalHeader.vue";
import CellDetailModal from "./cellDetail/CellDetailModal.vue";
import ActionMenuItem from "./control/ActionMenuItem.vue";
import TableControlColumns from "./control/Columns.vue";
import DeleteRows from "./control/DeleteRows.vue";
import Download from "./control/Download.vue";
import Truncate from "./control/Truncate.vue";

const columnsControl =
  useTemplateRef<InstanceType<typeof TableControlColumns>>("columnsControl");
const downloadControl =
  useTemplateRef<InstanceType<typeof Download>>("downloadControl");
const truncateControl =
  useTemplateRef<InstanceType<typeof Truncate>>("truncateControl");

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
    rowDetailsLink?: (row: TableRow) => string;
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
    let errorMessage = "";
    const tableData: ITableDataResponse = await fetchTableData(
      props.schemaId,
      props.tableId,
      {
        limit: settings.value.pageSize,
        offset: (settings.value.page - 1) * settings.value.pageSize,
        orderby: settings.value.orderby.column
          ? {
              [settings.value.orderby.column]: settings.value.orderby.direction,
            }
          : {},
        searchTerms: settings.value.search,
        filter: effectiveFilter.value,
      }
    ).catch((error) => {
      errorMessage = error.message;
      return { rows: [], count: 0 };
    });

    const rows: TableRow[] = await addIdentifiersToRows(tableData.rows || []);

    return {
      tableMetadata,
      rows,
      count: tableData.count,
      errorMessage,
    };
  },
  { watch: [fetchSettingsKey] }
);

watch(data, () => {
  const lastPage = Math.max(
    1,
    Math.ceil((data.value?.count ?? 0) / settings.value.pageSize)
  );
  if (settings.value.page > lastPage) {
    settings.value.page = lastPage;
  }
});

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

const orderedColumns = computed<TableColumn[]>(() => {
  const defaultColumns = defaultSortedColumns.value;
  const columnById = new Map(
    defaultColumns.map((column) => [column.id, column])
  );
  const columnsInSavedOrder = (settings.value.orderedColumns ?? []).flatMap(
    ({ id, visible }) => {
      const column = columnById.get(id);
      return column ? [{ column, visible }] : [];
    }
  );
  if (!columnsInSavedOrder.length) {
    return defaultColumns.map((column) => ({ column, visible: true }));
  }
  return addMissingColumnsHiddenAfterPredecessor(
    columnsInSavedOrder,
    defaultColumns
  );
});

function addMissingColumnsHiddenAfterPredecessor(
  columnsInSavedOrder: TableColumn[],
  defaultColumns: IColumn[]
): TableColumn[] {
  const columnsInOrder = [...columnsInSavedOrder];
  defaultColumns.forEach((column, index) => {
    if (columnsInOrder.some((item) => item.column === column)) {
      return;
    }
    const predecessor = defaultColumns[index - 1];
    const insertAt =
      columnsInOrder.findIndex((item) => item.column === predecessor) + 1;
    columnsInOrder.splice(insertAt, 0, { column, visible: false });
  });
  return columnsInOrder;
}

const sortedVisibleColumns = computed<IColumn[]>(() =>
  orderedColumns.value
    .filter(({ visible }) => visible)
    .map(({ column }) => column)
);

const detailsLinkColumnId = computed<string | undefined>(() =>
  props.rowDetailsLink
    ? sortedVisibleColumns.value.find(
        (column) =>
          column.key === 1 &&
          !isRefType(column) &&
          !column.columnType.endsWith("_ARRAY")
      )?.id
    : undefined
);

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

function handleColumnsUpdate(newColumns: TableColumn[]) {
  settings.value.orderedColumns = newColumns.map(({ column, visible }) => ({
    id: column.id,
    visible,
  }));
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
  showEditModal.value = true;
}

function onAddRowClicked() {
  showAddModal.value = true;
}

async function afterClose() {
  await refresh();
}

async function afterRowDeleted() {
  // maybe notify user, and do more stuff
  await refresh();
}

function handleUpdateSettings(newSettings: ITableSettings) {
  settings.value = newSettings;
  searchValue.value = newSettings.search || "";
}
</script>
