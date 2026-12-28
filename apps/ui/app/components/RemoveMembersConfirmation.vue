<script setup lang="ts">
import { computed, ref } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import type { MemberRow } from "../interfaces/interfaces";
import { getAdminErrorMessage } from "../util/adminUtils";
import {
  getUnmanageableMembersError,
  removeMembers,
} from "../util/memberUtils";

const props = defineProps<{
  schemaId: string;
  members: MemberRow[];
  assignableRoles: string[];
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits<{
  removed: [];
}>();

const errorMessage = ref("");
const removing = ref(false);

const permissionError = computed(() =>
  getUnmanageableMembersError(props.members, props.assignableRoles)
);

async function confirmRemove() {
  removing.value = true;
  errorMessage.value = "";
  try {
    await removeMembers(props.schemaId, props.members);
    visible.value = false;
    emit("removed");
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(
      error,
      "Error removing member(s)"
    );
  } finally {
    removing.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    title="Remove member(s)"
    max-width="max-w-3xl"
    size="medium"
  >
    <div class="p-8 flex flex-col gap-4 text-title-contrast">
      <FormError
        v-if="permissionError || errorMessage"
        id="remove-members-error"
        :message="permissionError || errorMessage"
        :showPrevNextButtons="false"
      />
      <p>
        Are you sure you want to remove the following member(s) from this
        schema?
      </p>
      <ul class="list-disc pl-5">
        <li
          v-for="member in members"
          :key="member._rowIdString"
          class="break-words"
        >
          <strong>{{ member.email }}</strong> ({{ member.role }})
        </li>
      </ul>
      <p>The user accounts themselves are not deleted.</p>
    </div>

    <template #footer>
      <menu class="flex items-center justify-end gap-4 h-modal-footer">
        <Button type="secondary" :disabled="removing" @click="visible = false">
          Cancel
        </Button>
        <Button
          type="primary"
          :disabled="removing || !!permissionError"
          @click="confirmRemove"
        >
          Remove
          <BaseIcon
            v-if="removing"
            class="inline animate-spin"
            name="ProgressActivity"
          />
        </Button>
      </menu>
    </template>
  </Modal>
</template>
