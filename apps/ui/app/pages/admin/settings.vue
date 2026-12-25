<script setup lang="ts">
import { definePageMeta } from "#imports";
import { computed, ref } from "vue";
import type {
  ITableMetaData,
  TableRow,
} from "../../../../metadata-utils/src/types.ts";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import FormError from "../../../../tailwind-components/app/components/form/Error.vue";
import CellDetailModal from "../../../../tailwind-components/app/components/table/cellDetail/CellDetailModal.vue";
import TableInteractive from "../../../../tailwind-components/app/components/table/TableInteractive.vue";
import type {
  cellPayload,
  ITableSettings,
  RowActionItem,
} from "../../../../tailwind-components/types/types.ts";
import DeleteSettingsConfirmation from "../../components/DeleteSettingsConfirmation.vue";
import SettingModal from "../../components/SettingModal.vue";
import type {
  SettingsRow,
  SettingModalMode,
} from "../../interfaces/interfaces.ts";
import {
  getAdminErrorMessage,
  paginateRows,
  sortRows,
} from "../../util/adminUtils";
import { filterSettings, getSettings } from "../../util/settingsUtils";

definePageMeta({
  middleware: "admin-only",
});

const SETTINGS_TABLE_ID = "settings";

const TABLE_FEATURES = {
  showSearch: true,
  showStickyHeader: true,
  showViewDetails: true,
};

const TABLE_PERMISSIONS = {
  canInsert: true,
  canUpdate: true,
  canDelete: true,
  canModifySelection: true,
  isRowLevel: false,
};

const TABLE_METADATA: ITableMetaData = {
  id: SETTINGS_TABLE_ID,
  schemaId: SETTINGS_TABLE_ID,
  name: SETTINGS_TABLE_ID,
  label: "Settings",
  tableType: "DATA",
  columns: [
    { id: "key", label: "Key", columnType: "STRING" },
    { id: "value", label: "Value", columnType: "TEXT" },
  ],
};

const settings = ref<SettingsRow[]>([]);
const loadErrorMessage = ref("");
const selectedRows = ref<Map<string, SettingsRow>>(new Map());
const tableSettings = ref<ITableSettings>({
  page: 1,
  pageSize: 50,
  orderby: { column: "key", direction: "ASC" },
});
const showCellDetailSideModal = ref(false);
const cellDetailPayload = ref<cellPayload>();
const showSettingModal = ref(false);
const settingModalMode = ref<SettingModalMode>("create");
const settingInModal = ref<SettingsRow>();
const showDeleteModal = ref(false);
const keysToDelete = ref<string[]>([]);

const settingKeys = computed(() => settings.value.map(({ key }) => key));

const matchingSettings = computed<SettingsRow[]>(() =>
  sortRows(
    filterSettings(settings.value, tableSettings.value.search),
    tableSettings.value.orderby.column,
    tableSettings.value.orderby.direction
  )
);

const settingsShown = computed<SettingsRow[]>(() =>
  paginateRows(
    matchingSettings.value,
    tableSettings.value.page,
    tableSettings.value.pageSize
  )
);

await loadSettings();

async function loadSettings() {
  loadErrorMessage.value = "";
  try {
    settings.value = await getSettings();
    goToExistingPage();
  } catch (error) {
    loadErrorMessage.value = getAdminErrorMessage(
      error,
      "Error loading settings"
    );
  }
}

function goToExistingPage() {
  const { page, pageSize } = tableSettings.value;
  const lastPage = Math.max(
    1,
    Math.ceil(matchingSettings.value.length / pageSize)
  );
  tableSettings.value.page = Math.min(page, lastPage);
}

function openSettingModal(mode: SettingModalMode, key?: string) {
  settingModalMode.value = mode;
  settingInModal.value = settings.value.find((setting) => setting.key === key);
  showSettingModal.value = true;
}

function openDeleteModal(keys: string[]) {
  keysToDelete.value = keys;
  showDeleteModal.value = true;
}

async function handleDeleted() {
  keysToDelete.value.forEach((key) => selectedRows.value.delete(key));
  await loadSettings();
}

function handleCellClicked(payload: cellPayload) {
  cellDetailPayload.value = payload;
  showCellDetailSideModal.value = true;
}

function handleToggleRowSelection(row: TableRow) {
  if (!selectedRows.value.delete(row._rowIdString)) {
    selectedRows.value.set(row._rowIdString, row as SettingsRow);
  }
}

function settingRowActions({ _rowIdString }: TableRow): RowActionItem[] {
  return [
    {
      label: "View setting",
      icon: "info",
      opensDialog: true,
      onSelect: () => openSettingModal("view", _rowIdString),
    },
    {
      label: "Edit setting",
      icon: "edit",
      opensDialog: true,
      onSelect: () => openSettingModal("edit", _rowIdString),
    },
    {
      label: "Delete setting",
      icon: "trash",
      opensDialog: true,
      onSelect: () => openDeleteModal([_rowIdString]),
    },
  ];
}

function handleRowAction({ action }: { action: string }) {
  const selectedKeys = Array.from(selectedRows.value.keys());
  switch (action) {
    case "delete-selection":
      openDeleteModal(selectedKeys);
      break;
    case "edit-selection":
      openSettingModal("edit", selectedKeys[0]);
      break;
    case "view-details":
      openSettingModal("view", selectedKeys[0]);
      break;
    case "select-all-on-page":
      settingsShown.value.forEach((setting) =>
        selectedRows.value.set(setting._rowIdString, setting)
      );
      break;
    case "select-none":
      selectedRows.value.clear();
      break;
  }
}
</script>

<template>
  <FormError
    v-if="loadErrorMessage"
    id="load-settings-error"
    class="mb-4"
    :message="loadErrorMessage"
    :showPrevNextButtons="false"
  />

  <TableInteractive
    :features="TABLE_FEATURES"
    :permissions="TABLE_PERMISSIONS"
    :rows="settingsShown"
    :rowCount="matchingSettings.length"
    :selectedRows="selectedRows"
    :settings="tableSettings"
    :tableMetadata="TABLE_METADATA"
    :rowActions="settingRowActions"
    searchPlaceholder="Search settings"
    @update:settings="tableSettings = $event"
    @cellClicked="handleCellClicked"
    @rowAction="handleRowAction"
    @toggleRowSelection="handleToggleRowSelection"
  >
    <template #buttons>
      <Button
        id="create-setting"
        type="primary"
        size="medium"
        icon="add-circle"
        @click="openSettingModal('create')"
      >
        Create setting
      </Button>
    </template>
  </TableInteractive>

  <CellDetailModal
    v-if="cellDetailPayload"
    :payload="cellDetailPayload"
    :schemaId="SETTINGS_TABLE_ID"
    v-model:showModal="showCellDetailSideModal"
  />

  <SettingModal
    v-if="showSettingModal"
    v-model:visible="showSettingModal"
    :mode="settingModalMode"
    :setting="settingInModal"
    :existingKeys="settingKeys"
    @saved="loadSettings"
  />

  <DeleteSettingsConfirmation
    v-if="showDeleteModal"
    v-model:visible="showDeleteModal"
    :settingKeys="keysToDelete"
    @deleted="handleDeleted"
  />
</template>
