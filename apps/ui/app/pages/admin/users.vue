<script setup lang="ts">
import { definePageMeta } from "#imports";
import { computed, ref } from "vue";
import type {
  ITableMetaData,
  TableRow,
} from "../../../../metadata-utils/src/types.ts";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import ActionMenuItem from "../../../../tailwind-components/app/components/table/control/ActionMenuItem.vue";
import CellDetailModal from "../../../../tailwind-components/app/components/table/cellDetail/CellDetailModal.vue";
import TableInteractive from "../../../../tailwind-components/app/components/table/TableInteractive.vue";
import { errorToMessage } from "../../../../tailwind-components/app/utils/errorToMessage";
import { useSession } from "../../../../tailwind-components/app/composables/useSession";
import type {
  cellPayload,
  ITableSettings,
} from "../../../../tailwind-components/types/types.ts";
import DeleteUserConfirmation from "../../components/DeleteUserConfirmation.vue";
import EditUserModal from "../../components/EditUserModal.vue";
import NewUserModal from "../../components/NewUserModal.vue";
import TokenManagement from "../../components/TokenManagement.vue";
import useAdminSettings from "../../composables/useAdminSettings.ts";
import type { User } from "../../interfaces/interfaces.ts";
import { paginateRows, sortRows } from "../../util/adminUtils";

/**
 * Todo:
 *
 * Make buttons double click safe
 */

definePageMeta({
  middleware: "admin-only",
});

const USER_SCHEMA_ID = "users";
const SYSTEM_USERS = ["anonymous", "admin", "user"];
const DEFAULT_TABLE_SETTINGS: ITableSettings = {
  page: 1,
  pageSize: 50,
  orderby: {
    column: "email",
    direction: "ASC",
  },
};

const tableFeatures = {
  showSearch: true,
  showStickyHeader: true,
  showViewDetails: false,
};

const tablePermissions = {
  canInsert: true,
  canUpdate: true,
  canDelete: true,
  canModifySelection: true,
  isRowLevel: false,
};

const tableMetadata: ITableMetaData = {
  id: "users",
  schemaId: "users",
  name: "users",
  label: "Users",
  tableType: "DATA",
  columns: [
    {
      columnType: "STRING",
      id: "email",
      name: "email",
      label: "Name / Email",
    },
    {
      columnType: "BOOL",
      id: "enabled",
      name: "enabled",
      label: "Enabled",
    },
    {
      columnType: "STRING_ARRAY",
      id: "roles",
      name: "roles",
      label: "Roles",
    },
    {
      columnType: "STRING_ARRAY",
      id: "tokens",
      name: "tokens",
      label: "Tokens",
    },
  ],
};

const showCellDetailSideModal = ref(false);
const cellDetailPayload = ref<cellPayload>();
const showEditUserModal = ref(false);
const showNewUserModal = ref(false);
const showTokenModal = ref(false);
const showDeleteUserModal = ref(false);
const selectedUser = ref<User | null>(null);
const deleteUsersErrorMessage = ref<string>();
const deletingUsers = ref(false);

const { session } = await useSession();

const selectedRows = ref<Map<string, User>>(new Map());
const usersForDeletion = ref<User[]>([]);
const skippedSystemUsers = ref<User[]>([]);

const tableSettings = ref<ITableSettings>(DEFAULT_TABLE_SETTINGS);
const adminSettings = await useAdminSettings();

const matchingUsers = computed<User[]>(() => {
  const notLoggedIn = (user: User) => user.email !== session.value?.email;
  const matchesSearch = (user: User) => {
    const search = tableSettings.value.search?.toLowerCase() || "";
    return !search
      ? user
      : user.email?.toLowerCase().includes(search) ||
          user.roles?.some((role: string) =>
            role.toLowerCase().includes(search)
          );
  };

  const filteredUsers = adminSettings.users
    .filter(notLoggedIn)
    .filter(matchesSearch);

  return sortRows(
    filteredUsers,
    tableSettings.value.orderby?.column || "email",
    tableSettings.value.orderby?.direction || "ASC"
  );
});

const usersShown = computed<User[]>(() =>
  paginateRows(
    matchingUsers.value,
    tableSettings.value.page,
    tableSettings.value.pageSize
  )
);

function openEditUserModal(user: User) {
  selectedUser.value = user;
  showEditUserModal.value = true;
}

function showDeleteUserConfirmation(user?: User) {
  const candidates = user ? [user] : Array.from(selectedRows.value.values());
  if (!candidates.length) {
    return;
  }
  usersForDeletion.value = candidates.filter(
    (candidate) => !SYSTEM_USERS.includes(candidate.email)
  );
  skippedSystemUsers.value = candidates.filter((candidate) =>
    SYSTEM_USERS.includes(candidate.email)
  );
  showDeleteUserModal.value = true;
}

function openManageTokensModal(user: User) {
  selectedUser.value = user;
  showTokenModal.value = true;
}

function handleUpdateSettings(newSettings: ITableSettings) {
  tableSettings.value = newSettings;
}

function handleCellClicked(payload: cellPayload) {
  cellDetailPayload.value = payload;
  showCellDetailSideModal.value = true;
}

function handleToggleRowSelection(row: TableRow) {
  if (selectedRows.value.has(row._rowIdString)) {
    selectedRows.value.delete(row._rowIdString);
  } else {
    selectedRows.value.set(row._rowIdString, rowToUser(row));
  }
}

function handleRowAction(payload: { action: string }) {
  if ("action" in payload) {
    const action = payload.action;
    const singleRowSelected =
      selectedRows.value.size === 1
        ? usersShown.value.find((user) =>
            selectedRows.value.has(user._rowIdString)
          )
        : null;
    switch (action) {
      case "delete-selection":
        showDeleteUserConfirmation();
        break;
      case "edit-selection":
        if (singleRowSelected) {
          openEditUserModal(singleRowSelected);
        }
        break;
      case "select-all-on-page":
        usersShown.value.forEach((user) => {
          selectedRows.value.set(user._rowIdString, user);
        });
        break;
      case "select-none":
        selectedRows.value.clear();
        break;
    }
  }
}

function filterUsers(search: string, users: User[]): User[] {
  if (!search) {
    return users;
  } else {
    const lowerSearch = search.toLowerCase();
    return users.filter((user: User) => {
      return (
        user.email?.toLowerCase().includes(lowerSearch) ||
        user.roles?.some((role: string) =>
          role.toLowerCase().includes(lowerSearch)
        )
      );
    });
  }
}

function onDeleteUser(usersToDelete: User[]) {
  try {
    adminSettings.removeUsers(usersToDelete);
    usersToDelete.forEach((user) =>
      selectedRows.value.delete(user._rowIdString)
    );
    showDeleteUserModal.value = false;
  } catch (error) {
    deleteUsersErrorMessage.value = errorToMessage(
      error,
      "Error deleting user(s)"
    );
  } finally {
    deletingUsers.value = false;
  }
}

function rowToUser(row: TableRow): User {
  return row as User;
}
</script>

<template>
  <TableInteractive
    :features="tableFeatures"
    :permissions="tablePermissions"
    :rows="usersShown"
    :rowCount="matchingUsers.length"
    :selectedRows="selectedRows"
    :settings="tableSettings"
    :tableMetadata="tableMetadata"
    searchPlaceholder="Search users"
    @update:settings="handleUpdateSettings"
    @cellClicked="handleCellClicked"
    @rowAction="handleRowAction"
    @toggleRowSelection="handleToggleRowSelection"
  >
    <template #row-action="{ row, hide }">
      <ActionMenuItem
        :id="`edit-user-${row.email}`"
        icon="edit"
        label="Edit user"
        @click="
          hide();
          openEditUserModal(rowToUser(row));
        "
      />
      <ActionMenuItem
        v-if="Array.isArray(row.tokens) && row.tokens.length"
        :id="`manage-tokens-${row.email}`"
        icon="list"
        :label="`Manage tokens (${row.tokens?.length})`"
        @click="
          hide();
          openManageTokensModal(rowToUser(row));
        "
      />
      <ActionMenuItem
        v-if="!SYSTEM_USERS.includes(rowToUser(row).email)"
        :id="`delete-user-${row.email}`"
        icon="trash"
        label="Delete user"
        @click="
          hide();
          showDeleteUserConfirmation(rowToUser(row));
        "
      />
    </template>

    <template #buttons>
      <Button
        type="primary"
        size="medium"
        icon="add-circle"
        @click="showNewUserModal = true"
      >
        Create user
      </Button>
    </template>
  </TableInteractive>

  <CellDetailModal
    v-if="cellDetailPayload"
    :payload="cellDetailPayload"
    :schemaId="USER_SCHEMA_ID"
    v-model:showModal="showCellDetailSideModal"
  />

  <NewUserModal v-if="showNewUserModal" v-model:visible="showNewUserModal" />

  <EditUserModal
    v-if="selectedUser && showEditUserModal"
    v-model:visible="showEditUserModal"
    :user="selectedUser"
  />

  <DeleteUserConfirmation
    v-if="showDeleteUserModal"
    v-model:visible="showDeleteUserModal"
    :users="usersForDeletion"
    :systemUsers="skippedSystemUsers"
    :errorMessage="deleteUsersErrorMessage"
    :deletingInProgress="deletingUsers"
    @deleteUser="onDeleteUser"
  />

  <TokenManagement
    v-if="selectedUser && showTokenModal"
    v-model:visible="showTokenModal"
    :user="selectedUser"
    @userUpdated="adminSettings.reloadAdminData"
  />
</template>
