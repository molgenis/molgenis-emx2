<script setup lang="ts">
import { computed, ref } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Field from "../../../tailwind-components/app/components/Field.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Message from "../../../tailwind-components/app/components/Message.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import type { MemberRow } from "../interfaces/interfaces";
import { getAdminErrorMessage } from "../util/adminUtils";
import {
  addMember,
  changeMemberRole,
  findReplacedRole,
  getUnmanageableMembersError,
  hasRole,
} from "../util/memberUtils";

const props = defineProps<{
  schemaId: string;
  members: MemberRow[];
  assignableRoles: string[];
  /** the member to edit, leave out to add a new member */
  member?: MemberRow;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits<{
  saved: [];
}>();

const username = ref(props.member?.email ?? "");
const roleName = ref<string | null>(props.member?.role ?? null);
const errorMessage = ref("");
const saving = ref(false);

const permissionError = computed(() =>
  getUnmanageableMembersError(
    [props.member, replacedMember.value].filter((member) => !!member),
    props.assignableRoles
  )
);

const newMember = computed(() => ({
  email: props.member?.email ?? username.value.trim(),
  role: roleName.value ?? "",
}));

const isUnchanged = computed(() => roleName.value === props.member?.role);

const roleError = computed(() =>
  !isUnchanged.value && hasRole(props.members, newMember.value)
    ? `'${newMember.value.email}' already has the role '${newMember.value.role}'`
    : ""
);

const replacedRole = computed(() => replacedMember.value?.role);

const replacedMember = computed(() => {
  const replaced = roleName.value
    ? findReplacedRole(props.members, newMember.value)
    : undefined;
  return replaced && replaced !== props.member?.role
    ? { email: newMember.value.email, role: replaced }
    : undefined;
});

const canSave = computed(
  () =>
    !!newMember.value.email &&
    !!newMember.value.role &&
    !isUnchanged.value &&
    !roleError.value &&
    !permissionError.value &&
    !saving.value
);

async function save() {
  saving.value = true;
  errorMessage.value = "";
  try {
    if (props.member) {
      await changeMemberRole(
        props.schemaId,
        props.member,
        newMember.value.role
      );
    } else {
      await addMember(props.schemaId, newMember.value);
    }
    visible.value = false;
    emit("saved");
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(error, "Error saving member");
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    :title="member ? 'Edit member' : 'Add member'"
    :subtitle="member?.email"
    max-width="max-w-3xl"
    size="large"
  >
    <div class="p-8 flex flex-col gap-8">
      <FormError
        v-if="permissionError || errorMessage"
        id="member-modal-error"
        :message="permissionError || errorMessage"
        :showPrevNextButtons="false"
      />
      <Field
        v-if="!member"
        id="member-modal-username"
        v-model="username"
        type="STRING"
        label="Username"
        description="Enter a username or email address. Use 'user' for everyone who is signed in, or 'anonymous' for everyone."
        :disabled="saving"
        required
      />
      <Field
        id="member-modal-role"
        v-model="roleName"
        type="ENUM"
        label="Role"
        :allowedValues="assignableRoles"
        :disabled="saving"
        required
        :invalid="!!roleError"
        :errorMessage="roleError"
      />
      <Message
        v-if="replacedRole && !permissionError"
        id="member-modal-replaced-role"
        class="gap-3"
      >
        <BaseIcon name="info" class="min-h-6 min-w-6 self-start" />
        <p class="text-title-contrast">
          '{{ newMember.email }}' already has the role '{{ replacedRole }}'.
          Saving replaces it with '{{ newMember.role }}'.
        </p>
      </Message>
    </div>

    <template #footer>
      <menu class="flex items-center justify-end gap-4 h-modal-footer">
        <Button type="secondary" :disabled="saving" @click="visible = false">
          Cancel
        </Button>
        <Button type="primary" :disabled="!canSave" @click="save">
          Save
          <BaseIcon
            v-if="saving"
            class="inline animate-spin"
            name="ProgressActivity"
          />
        </Button>
      </menu>
    </template>
  </Modal>
</template>
