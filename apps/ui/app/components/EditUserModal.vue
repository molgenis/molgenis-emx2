<script setup lang="ts">
import { computed, ref, watch } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Field from "../../../tailwind-components/app/components/Field.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Message from "../../../tailwind-components/app/components/Message.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import Table from "../../../tailwind-components/app/components/Table.vue";
import TableCell from "../../../tailwind-components/app/components/TableCell.vue";
import TableHead from "../../../tailwind-components/app/components/TableHead.vue";
import TableHeadRow from "../../../tailwind-components/app/components/TableHeadRow.vue";
import TableRow from "../../../tailwind-components/app/components/TableRow.vue";
import useAdminSettings from "../composables/useAdminSettings.ts";
import type { Role, UpdateUser, User } from "../interfaces/interfaces.ts";
import {
  getSchemaRoleNames,
  isSystemRole,
  isValidPassword,
  getAdminErrorMessage,
  getPasswordError,
  getRepeatPasswordError,
  updateUser,
} from "../util/adminUtils";
import PasswordField from "./PasswordField.vue";

const USERS_WITH_FIXED_ENABLED_STATE = ["admin", "anonymous"];

const props = defineProps<{
  user: User;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const adminSettings = await useAdminSettings();

const originalRoles = adminSettings.getRolesForUser(props.user.email);

const isEnabled = ref<boolean>(props.user.enabled);
const assignedRoles = ref<Role[]>([...originalRoles]);
const newRoleSchemaId = ref<string | null>(null);
const newRoleName = ref<string | null>(null);
const schemaRoleNames = ref<string[]>([]);
const loadingSchemaRoles = ref(false);
const password = ref("");
const password2 = ref("");
const errorMessage = ref("");
const saving = ref(false);

const canToggleEnabled = computed(
  () => !USERS_WITH_FIXED_ENABLED_STATE.includes(props.user.email)
);

const schemaIds = computed(() =>
  adminSettings.schemas
    .map((schema) => schema.id)
    .sort((a, b) => a.localeCompare(b))
);

const sortedAssignedRoles = computed(() =>
  [...assignedRoles.value].sort(
    (a, b) =>
      a.schemaId.localeCompare(b.schemaId) || a.role.localeCompare(b.role)
  )
);

const availableRoleNames = computed(() =>
  schemaRoleNames.value
    .filter(
      (roleName) =>
        !assignedRoles.value.some(
          (assigned) =>
            assigned.schemaId === newRoleSchemaId.value &&
            assigned.role === roleName
        )
    )
    .sort((a, b) => a.localeCompare(b))
);

const replacedRole = computed(() => {
  const roleName = newRoleName.value;
  if (!newRoleSchemaId.value || !roleName) {
    return undefined;
  }
  return assignedRoles.value.find(
    (assigned) =>
      assigned.schemaId === newRoleSchemaId.value &&
      isSystemRole(assigned.role) === isSystemRole(roleName)
  );
});

const addedRoles = computed(() =>
  assignedRoles.value.filter((role) => !includesRole(originalRoles, role))
);

const revokedRoles = computed(() =>
  originalRoles.filter((role) => !includesRole(assignedRoles.value, role))
);

const passwordErrorMessage = computed(() => getPasswordError(password.value));
const repeatPasswordErrorMessage = computed(() =>
  getRepeatPasswordError(password.value, password2.value)
);
const isPasswordChangeValid = computed(
  () =>
    (!password.value && !password2.value) ||
    isValidPassword(password.value, password2.value)
);

const hasChanges = computed(
  () =>
    addedRoles.value.length > 0 ||
    revokedRoles.value.length > 0 ||
    !!password.value ||
    isEnabled.value !== props.user.enabled
);

const canSave = computed(
  () => hasChanges.value && isPasswordChangeValid.value && !saving.value
);

watch(newRoleSchemaId, loadSchemaRoles);

async function loadSchemaRoles(schemaId: string | null) {
  schemaRoleNames.value = [];
  newRoleName.value = null;
  if (!schemaId) {
    return;
  }
  loadingSchemaRoles.value = true;
  try {
    const roleNames = await getSchemaRoleNames(schemaId);
    if (newRoleSchemaId.value === schemaId) {
      schemaRoleNames.value = roleNames;
    }
  } catch (error) {
    if (newRoleSchemaId.value === schemaId) {
      errorMessage.value = getAdminErrorMessage(
        error,
        `Error loading the roles of schema '${schemaId}'`
      );
    }
  } finally {
    if (newRoleSchemaId.value === schemaId) {
      loadingSchemaRoles.value = false;
    }
  }
}

function includesRole(roles: Role[], role: Role): boolean {
  return roles.some(
    (candidate) =>
      candidate.schemaId === role.schemaId && candidate.role === role.role
  );
}

function addRole() {
  if (!newRoleSchemaId.value || !newRoleName.value) {
    return;
  }
  const roleToAdd = {
    schemaId: newRoleSchemaId.value,
    role: newRoleName.value,
  };
  const toReplace = replacedRole.value;
  assignedRoles.value = [
    ...assignedRoles.value.filter((assigned) => assigned !== toReplace),
    roleToAdd,
  ];
  newRoleName.value = null;
}

function removeRole(role: Role) {
  assignedRoles.value = assignedRoles.value.filter(
    (assigned) => assigned !== role
  );
}

async function save() {
  if (!canSave.value) {
    return;
  }
  const editedUser: UpdateUser = {
    email: props.user.email,
    roles: addedRoles.value,
    revokedRoles: revokedRoles.value,
  };
  if (canToggleEnabled.value) {
    editedUser.enabled = isEnabled.value;
  }
  if (password.value) {
    editedUser.password = password.value;
  }

  saving.value = true;
  errorMessage.value = "";
  try {
    await updateUser(editedUser);
    await adminSettings.reloadAdminData();
    visible.value = false;
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(error, "Error saving user");
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    :title="`Edit user: ${user.email}`"
    max-width="max-w-9/10"
  >
    <div class="h-full overflow-y-auto p-12.5">
      <FormError
        v-if="errorMessage"
        id="user-modal-error"
        class="mb-8"
        :message="errorMessage"
        :show-prev-next-buttons="false"
      />

      <Field
        v-if="canToggleEnabled"
        id="user-modal-enabled"
        class="pb-8"
        type="BOOL"
        label="Status"
        trueLabel="Enabled"
        falseLabel="Disabled"
        align="horizontal"
        :showClearButton="false"
        v-model="isEnabled"
      />

      <div id="user-modal-roles" class="pb-8 flex flex-col gap-2">
        <span class="text-title-contrast font-bold">Roles</span>
        <Table>
          <template #head>
            <TableHeadRow>
              <TableHead class="text-table-column-header">Schema</TableHead>
              <TableHead class="text-table-column-header">Role</TableHead>
              <TableHead class="text-table-column-header">Type</TableHead>
              <TableHead class="w-0"></TableHead>
            </TableHeadRow>
          </template>
          <template #body>
            <TableRow v-if="!sortedAssignedRoles.length">
              <TableCell colspan="4" class="text-title-contrast">
                This user has no roles
              </TableCell>
            </TableRow>
            <TableRow
              v-for="role in sortedAssignedRoles"
              :key="`${role.schemaId}/${role.role}`"
            >
              <TableCell>{{ role.schemaId }}</TableCell>
              <TableCell>{{ role.role }}</TableCell>
              <TableCell>
                {{ isSystemRole(role.role) ? "System" : "Custom" }}
              </TableCell>
              <TableCell>
                <Button
                  iconOnly
                  type="inline"
                  icon="trash"
                  :label="`Remove role ${role.role} in ${role.schemaId}`"
                  @click="removeRole(role)"
                />
              </TableCell>
            </TableRow>
          </template>
        </Table>
      </div>

      <div class="pb-8 flex flex-col gap-4">
        <span class="text-title-contrast font-bold">Add role</span>
        <div class="flex flex-wrap gap-4 items-start">
          <Field
            id="user-modal-role-schema"
            class="flex-1 min-w-64"
            type="ENUM"
            label="Schema"
            v-model="newRoleSchemaId"
            :allowedValues="schemaIds"
          />
          <Field
            id="user-modal-role-name"
            class="flex-1 min-w-64"
            type="ENUM"
            label="Role"
            v-model="newRoleName"
            :allowedValues="availableRoleNames"
            :disabled="!newRoleSchemaId || loadingSchemaRoles"
          />
          <Button
            id="user-modal-add-role"
            class="mt-6"
            type="secondary"
            icon="plus"
            :disabled="!newRoleSchemaId || !newRoleName"
            @click="addRole"
          >
            Add role
          </Button>
        </div>
        <Message
          v-if="replacedRole"
          id="user-modal-replaced-role"
          class="gap-3"
        >
          <BaseIcon name="info" class="min-h-6 min-w-6" />
          <p class="text-title-contrast">
            A user has one
            {{ isSystemRole(replacedRole.role) ? "system" : "custom" }} role per
            schema. Adding {{ newRoleName }} replaces {{ replacedRole.role }} in
            '{{ replacedRole.schemaId }}'.
          </p>
        </Message>
      </div>

      <div class="flex flex-col gap-4">
        <div>
          <span class="text-title-contrast font-bold">Change password</span>
          <p class="text-input-description text-body-sm">
            Leave empty to keep the current password.
          </p>
        </div>
        <PasswordField
          id="user-modal-password"
          label="New password"
          autocomplete="new-password"
          v-model="password"
          :errorMessage="passwordErrorMessage"
        />
        <PasswordField
          id="user-modal-password-repeat"
          label="Repeat new password"
          autocomplete="new-password"
          v-model="password2"
          :errorMessage="repeatPasswordErrorMessage"
        />
      </div>
    </div>

    <template #footer>
      <div class="flex w-full justify-end items-center flex-none">
        <menu class="flex items-center justify-end h-modal-footer">
          <div class="flex gap-4">
            <Button
              id="user-modal-cancel"
              type="secondary"
              :disabled="saving"
              @click="visible = false"
            >
              Cancel
            </Button>
            <Button
              id="user-modal-save"
              type="primary"
              :disabled="!canSave"
              @click="save"
            >
              Save
              <BaseIcon
                v-if="saving"
                class="inline animate-spin"
                name="ProgressActivity"
              />
            </Button>
          </div>
        </menu>
      </div>
    </template>
  </Modal>
</template>
