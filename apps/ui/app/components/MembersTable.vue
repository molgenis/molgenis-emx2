<script setup lang="ts">
import { ref } from "vue";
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
import type { MemberRow } from "../interfaces/interfaces.ts";
import { getAdminErrorMessage } from "../util/adminUtils";
import { filterMembers, getMembers } from "../util/memberUtils";
import MemberModal from "./MemberModal.vue";
import RemoveMembersConfirmation from "./RemoveMembersConfirmation.vue";

const props = defineProps<{
  schemaId: string;
}>();

const MEMBERS_TABLE_ID = "members";

const TABLE_FEATURES = {
  showSearch: true,
  showStickyHeader: true,
  showViewDetails: false,
};

const TABLE_PERMISSIONS = {
  canInsert: true,
  canUpdate: true,
  canDelete: true,
  canModifySelection: true,
  isRowLevel: false,
};

const TABLE_METADATA: ITableMetaData = {
  id: MEMBERS_TABLE_ID,
  schemaId: MEMBERS_TABLE_ID,
  name: MEMBERS_TABLE_ID,
  label: "Members",
  tableType: "DATA",
  columns: [
    { id: "email", label: "User", columnType: "STRING" },
    { id: "role", label: "Role", columnType: "STRING" },
  ],
};

const members = ref<MemberRow[]>([]);
const assignableRoles = ref<string[]>([]);
const loadErrorMessage = ref("");
const showCellDetailSideModal = ref(false);
const cellDetailPayload = ref<cellPayload>();
const showMemberModal = ref(false);
const memberInModal = ref<MemberRow>();
const showRemoveModal = ref(false);
const membersToRemove = ref<MemberRow[]>([]);

const {
  tableSettings,
  selectedRows,
  matchingRows,
  rowsShown,
  toggleRowSelection,
  selectAllOnPage,
  selectNone,
} = useClientSideTable(members, filterMembers, "email");

await loadMembers();

async function loadMembers() {
  loadErrorMessage.value = "";
  try {
    const loaded = await getMembers(props.schemaId);
    members.value = loaded.members;
    assignableRoles.value = loaded.assignableRoles;
  } catch (error) {
    loadErrorMessage.value = getAdminErrorMessage(
      error,
      "Error loading members"
    );
  }
}

function openMemberModal(member?: MemberRow) {
  memberInModal.value = member;
  showMemberModal.value = true;
}

function openRemoveModal(candidates: MemberRow[]) {
  membersToRemove.value = candidates;
  showRemoveModal.value = true;
}

function handleCellClicked(payload: cellPayload) {
  cellDetailPayload.value = payload;
  showCellDetailSideModal.value = true;
}

function memberRowActions(row: TableRow): RowActionItem[] {
  const member = row as MemberRow;
  return [
    {
      label: "Edit member",
      icon: "edit",
      opensDialog: true,
      onSelect: () => openMemberModal(member),
    },
    {
      label: "Remove member",
      icon: "trash",
      opensDialog: true,
      onSelect: () => openRemoveModal([member]),
    },
  ];
}

function handleRowAction({ action }: { action: string }) {
  const selectedMembers = Array.from(selectedRows.value.values());
  switch (action) {
    case "delete-selection":
      openRemoveModal(selectedMembers);
      break;
    case "edit-selection":
      openMemberModal(selectedMembers[0]);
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
    id="load-members-error"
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
    :rowActions="memberRowActions"
    searchPlaceholder="Search members"
    @update:settings="tableSettings = $event"
    @cellClicked="handleCellClicked"
    @rowAction="handleRowAction"
    @toggleRowSelection="toggleRowSelection"
  >
    <template #buttons>
      <Button
        id="add-member"
        type="primary"
        size="medium"
        icon="add-circle"
        @click="openMemberModal()"
      >
        Add member
      </Button>
    </template>
  </TableInteractive>

  <CellDetailModal
    v-if="cellDetailPayload"
    :payload="cellDetailPayload"
    :schemaId="MEMBERS_TABLE_ID"
    v-model:showModal="showCellDetailSideModal"
  />

  <MemberModal
    v-if="showMemberModal"
    v-model:visible="showMemberModal"
    :schemaId="schemaId"
    :members="members"
    :assignableRoles="assignableRoles"
    :member="memberInModal"
    @saved="loadMembers"
  />

  <RemoveMembersConfirmation
    v-if="showRemoveModal"
    v-model:visible="showRemoveModal"
    :schemaId="schemaId"
    :members="membersToRemove"
    :assignableRoles="assignableRoles"
    @removed="loadMembers"
  />
</template>
