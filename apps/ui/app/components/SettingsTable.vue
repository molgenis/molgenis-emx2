<script setup lang="ts">
import { computed, ref } from "vue";
import type {
  ITableMetaData,
  TableRow,
} from "../../../metadata-utils/src/types.ts";
import Button from "../../../tailwind-components/app/components/Button.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import CellDetailModal from "../../../tailwind-components/app/components/table/cellDetail/CellDetailModal.vue";
import TableInteractive from "../../../tailwind-components/app/components/table/TableInteractive.vue";
import type {
  cellPayload,
  RowActionItem,
} from "../../../tailwind-components/types/types.ts";
import { useClientSideTable } from "../composables/useClientSideTable";
import DeleteSettingsConfirmation from "./DeleteSettingsConfirmation.vue";
import SettingModal from "./SettingModal.vue";
import type {
  SettingsRow,
  SettingModalMode,
} from "../interfaces/interfaces.ts";
import { getAdminErrorMessage } from "../util/adminUtils";
import { filterSettings, getSettings } from "../util/settingsUtils";

const props = defineProps<{
  /** the schema to manage the settings of, leave out for the system settings */
  schemaId?: string;
}>();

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
const showCellDetailSideModal = ref(false);
const cellDetailPayload = ref<cellPayload>();
const showSettingModal = ref(false);
const settingModalMode = ref<SettingModalMode>("create");
const settingInModal = ref<SettingsRow>();
const showDeleteModal = ref(false);
const keysToDelete = ref<string[]>([]);

const {
  tableSettings,
  selectedRows,
  matchingRows,
  rowsShown,
  toggleRowSelection,
  selectAllOnPage,
  selectNone,
} = useClientSideTable(settings, filterSettings, "key");

const settingKeys = computed(() => settings.value.map(({ key }) => key));

await loadSettings();

async function loadSettings() {
  loadErrorMessage.value = "";
  try {
    settings.value = await getSettings(props.schemaId);
  } catch (error) {
    loadErrorMessage.value = getAdminErrorMessage(
      error,
      "Error loading settings"
    );
  }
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

function handleCellClicked(payload: cellPayload) {
  cellDetailPayload.value = payload;
  showCellDetailSideModal.value = true;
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
      selectAllOnPage();
      break;
    case "select-none":
      selectNone();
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
    :rows="rowsShown"
    :rowCount="matchingRows.length"
    :selectedRows="selectedRows"
    :settings="tableSettings"
    :tableMetadata="TABLE_METADATA"
    :rowActions="settingRowActions"
    searchPlaceholder="Search settings"
    @update:settings="tableSettings = $event"
    @cellClicked="handleCellClicked"
    @rowAction="handleRowAction"
    @toggleRowSelection="toggleRowSelection"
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
    :schemaId="schemaId"
    :mode="settingModalMode"
    :setting="settingInModal"
    :existingKeys="settingKeys"
    @saved="loadSettings"
  />

  <DeleteSettingsConfirmation
    v-if="showDeleteModal"
    v-model:visible="showDeleteModal"
    :schemaId="schemaId"
    :settingKeys="keysToDelete"
    @deleted="loadSettings"
  />
</template>
