<script setup lang="ts">
import { ref } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import { getAdminErrorMessage } from "../util/adminUtils";
import { deleteSettings } from "../util/settingsUtils";

const props = defineProps<{
  settingKeys: string[];
  /** leave out for system settings */
  schemaId?: string;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits<{
  deleted: [];
}>();

const errorMessage = ref("");
const deleting = ref(false);

async function confirmDelete() {
  deleting.value = true;
  errorMessage.value = "";
  try {
    await deleteSettings(props.settingKeys, props.schemaId);
    visible.value = false;
    emit("deleted");
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(
      error,
      "Error deleting setting(s)"
    );
  } finally {
    deleting.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    title="Delete setting(s)"
    max-width="max-w-3xl"
    size="medium"
  >
    <div class="p-8 flex flex-col gap-4 text-title-contrast">
      <FormError
        v-if="errorMessage"
        id="delete-settings-error"
        :message="errorMessage"
        :showPrevNextButtons="false"
      />
      <p>Are you sure you want to delete the following setting(s)?</p>
      <ul class="list-disc pl-5">
        <li v-for="key in settingKeys" :key="key" class="break-words">
          <strong>{{ key }}</strong>
        </li>
      </ul>
      <p>This action cannot be undone.</p>
    </div>

    <template #footer>
      <menu class="flex items-center justify-end gap-4 h-modal-footer">
        <Button type="secondary" :disabled="deleting" @click="visible = false">
          Cancel
        </Button>
        <Button type="primary" :disabled="deleting" @click="confirmDelete">
          Delete
          <BaseIcon
            v-if="deleting"
            class="inline animate-spin"
            name="ProgressActivity"
          />
        </Button>
      </menu>
    </template>
  </Modal>
</template>
