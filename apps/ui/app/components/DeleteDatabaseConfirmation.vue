<script setup lang="ts">
import { ref, watch } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import { getAdminErrorMessage } from "../util/adminUtils";
import { deleteDatabase } from "../util/databaseUtils";

const props = defineProps<{
  databaseId: string;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits<{
  deleted: [];
}>();

const errorMessage = ref("");
const deleting = ref(false);

watch(visible, (isVisible) => {
  if (isVisible) {
    errorMessage.value = "";
  }
});

async function confirmDelete() {
  deleting.value = true;
  errorMessage.value = "";
  try {
    await deleteDatabase(props.databaseId);
    visible.value = false;
    emit("deleted");
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(error, "Error deleting database");
  } finally {
    deleting.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    title="Delete database"
    max-width="max-w-3xl"
    size="small"
  >
    <div class="p-8 flex flex-col gap-4 text-title-contrast">
      <FormError
        v-if="errorMessage"
        id="delete-database-error"
        :message="errorMessage"
        :showPrevNextButtons="false"
      />
      <p>
        Are you sure you want to delete database
        <strong>{{ databaseId }}</strong> and all its data? This action cannot
        be undone.
      </p>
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
