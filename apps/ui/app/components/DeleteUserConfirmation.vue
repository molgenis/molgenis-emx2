<script setup lang="ts">
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import type { User } from "../interfaces/interfaces.ts";

const props = defineProps<{
  users: User[];
  errorMessage?: string;
  systemUsers: User[];
  deletingInProgress?: boolean;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits(["deleteUser"]);

function onDeleteConfirm() {
  emit("deleteUser", props.users);
}

function onCancel() {
  visible.value = false;
}
</script>

<template>
  <Modal v-model:visible="visible" :title="`Delete user(s)`">
    <div class="overflow-y-auto text-sm text-title-contrast">
      <FormError
        v-if="props.errorMessage"
        id="delete-roles-error"
        :message="props.errorMessage"
        :showPrevNextButtons="false"
        class="mx-4 mt-4"
      />
      <div class="p-5">
        <div v-if="props.users.length" class="mb-4">
          <p>Are you sure you want to delete the user(s)</p>
          <div v-for="user in props.users" :key="user.email">
            <strong>
              {{ user.email }}
            </strong>
          </div>
          This action cannot be undone.
        </div>
        <div
          v-if="props.systemUsers.length"
          id="delete-system-users-warning"
          class="text-sm text-title-contrast"
        >
          <p>
            The following system users cannot be deleted and will be skipped:
          </p>
          <div v-for="user in props.systemUsers" :key="user.email">
            <strong>
              {{ user.email }}
            </strong>
          </div>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="flex justify-between items-center">
        <menu class="flex items-center justify-end h-modal-footer">
          <div class="flex gap-4">
            <Button type="secondary" @click="onCancel">Cancel</Button>
            <Button type="primary" @click="onDeleteConfirm">
              Delete
              <BaseIcon
                v-if="props.deletingInProgress"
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
