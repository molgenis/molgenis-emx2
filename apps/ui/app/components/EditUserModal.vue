<template>
  <Modal
    v-model:visible="visible"
    :title="`Edit user: ${userName}`"
    max-width="max-w-9/10"
  >
    <div class="overflow-y-auto">
      <div class="p-5">
        <div v-if="currentPasswordFieldVisible">
          <label class="text-title-contrast font-bold">Current password</label>
          <InputString
            id="Current password"
            v-model="currentPassword"
            :valid="changePasswordFormValid()"
            type="password"
            class="mb-2"
          />
        </div>

        <label class="text-title-contrast font-bold">New password</label>
        <InputString
          id="New password"
          v-model="password"
          :valid="password.length >= 8"
          :hasError="password.length < 8"
          type="password"
          class="mb-2"
        />

        <label class="text-title-contrast font-bold">Repeat new password</label>
        <InputString
          id="New password second time"
          v-model="password2"
          :valid="changePasswordFormValid()"
          :hasError="password !== password2"
          type="password"
        />
      </div>

      <div v-if="canToggleEnabled" class="p-5">
        <label class="text-title-contrast font-bold">Disable user</label>
        <InputRadioGroup
          id="disabledUserRadio"
          :options="[
            { value: true, label: 'Enabled' },
            { value: false, label: 'Disabled' },
          ]"
          v-model="isEnabled"
        />
      </div>

      <div class="p-5">
        <label class="text-title-contrast font-bold">Roles</label>

        <Table>
          <template #head>
            <TableHeadRow>
              <TableHead class="w-0"></TableHead>
              <TableHead class="text-table-column-header">Schema</TableHead>
              <TableHead class="text-table-column-header">Role</TableHead>
            </TableHeadRow>
          </template>
          <template #body>
            <TableRow v-if="!Object.keys(userRolesBySchema).length">
              <TableCell></TableCell>
              <TableCell> no roles found </TableCell>
              <TableCell></TableCell>
            </TableRow>

            <TableRow v-else v-for="role in userRolesBySchema">
              <TableCell>
                <Button
                  iconOnly
                  size="tiny"
                  icon="trash"
                  label="remove"
                  @click="removeRole(role)"
                />
              </TableCell>
              <TableCell>{{ role.schemaId }}</TableCell>
              <TableCell>{{ role.role }}</TableCell>
            </TableRow>
          </template>
        </Table>
      </div>

      <div class="p-5 pt-0 flex gap-2">
        <InputSelect id="select-schema" v-model="schema" :options="SchemaIds" />
        <InputSelect id="select-role" v-model="role" :options="roles" />
        <Button
          size="small"
          icon="plus"
          @click="addRole"
          class="whitespace-nowrap"
        >
          Add role
        </Button>
      </div>
    </div>

    <template #footer>
      <div class="m-1 text-title-contrast">
        <div v-if="password !== password2">Passwords do not match</div>
        <div v-if="password.length < 8 && password.length > 0">
          Password must be at least 8 characters
        </div>
        <div v-if="currentPasswordFieldVisible && currentPassword === ''">
          Current password is required to change password
        </div>
        <div class="flex gap-1">
          <Button
            icon="Plus"
            size="small"
            @click="saveUser()"
            :disabled="!isValidUser()"
          >
            Save
          </Button>
          <Button icon="Cross" size="small" @click="closeEditUserModal">
            Close
          </Button>
        </div>
      </div>
    </template>
  </Modal>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import Table from "../../../tailwind-components/app/components/Table.vue";
import TableCell from "../../../tailwind-components/app/components/TableCell.vue";
import TableHead from "../../../tailwind-components/app/components/TableHead.vue";
import TableHeadRow from "../../../tailwind-components/app/components/TableHeadRow.vue";
import TableRow from "../../../tailwind-components/app/components/TableRow.vue";
import InputRadioGroup from "../../../tailwind-components/app/components/input/RadioGroup.vue";
import InputSelect from "../../../tailwind-components/app/components/input/Select.vue";
import InputString from "../../../tailwind-components/app/components/input/String.vue";
import { useSession } from "../../../tailwind-components/app/composables/useSession";

import type {
  Role,
  SchemaInfo,
  UpdateUser,
  User,
} from "../interfaces/interfaces.ts";
import { isValidPassword, updateUser } from "../util/adminUtils";
import useAdminSettings from "../composables/useAdminSettings.ts";

const adminSettings = await useAdminSettings();

const { session } = await useSession();

const props = defineProps<{
  user: User;
  schemas: SchemaInfo[];
  roles: string[];
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const role = ref<string>("Viewer");
const schema = ref<string>(
  props.schemas.length ? props.schemas[0]?.id ?? "" : ""
);

const USERS_WITH_FIXED_ENABLED_STATE = ["admin", "anonymous"];

const userName = computed(() => props.user.email);
const canToggleEnabled = computed(
  () => !USERS_WITH_FIXED_ENABLED_STATE.includes(userName.value)
);
const isEnabled = ref<boolean>(props.user.enabled);
const revokedRoles = ref<Record<string, Role>>({});

const currentPasswordFieldVisible = computed(
  () => session.value?.email === userName.value
);

const currentPassword = ref<string>("");
const password = ref<string>("");
const password2 = ref<string>("");

const userRolesBySchema = ref<Record<string, Role>>(getRoles(props.user.email));

const SchemaIds = computed(() => {
  return props.schemas.map((schema) => schema.id);
});

const emit = defineEmits(["userUpdated"]);

function closeEditUserModal() {
  visible.value = false;
}

function addRole() {
  if (schema.value && role.value) {
    delete revokedRoles.value[schema.value];
    userRolesBySchema.value[schema.value] = {
      schemaId: schema.value,
      role: role.value,
    };
  }
}

function changePasswordFormValid(): boolean {
  let currentPasswordValid =
    !currentPasswordFieldVisible.value || currentPassword.value !== "";

  return (
    password.value === password2.value &&
    password2.value !== "" &&
    currentPasswordValid
  );
}

function removeRole(role: Role) {
  revokedRoles.value[role.schemaId] = role;
  delete userRolesBySchema.value[role.schemaId];
}

function getRoles(email: string): Record<string, Role> {
  const roles = adminSettings.getRolesForUser(email);
  return roles.reduce((accum, role) => {
    accum[role.schemaId] = role;
    return accum;
  }, {} as Record<string, Role>);
}

function isValidUser(): boolean {
  return password.value
    ? isValidPassword(password.value, password2.value) &&
        changePasswordFormValid()
    : true;
}

async function saveUser() {
  const editedUser: UpdateUser = {
    email: userName.value,
    enabled: isEnabled.value,
    roles: Object.values(userRolesBySchema.value),
    revokedRoles: Object.values(revokedRoles.value),
  };

  if (!canToggleEnabled.value) {
    delete editedUser.enabled;
  }

  if (changePasswordFormValid()) {
    editedUser.password = password.value;
    // editedUser.oldPassword = currentPassword.value;
  }

  await updateUser(editedUser);
  emit("userUpdated");
  visible.value = false;
}
</script>
