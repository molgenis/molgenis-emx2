<script setup lang="ts">
import { ref, watch } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Field from "../../../tailwind-components/app/components/Field.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import { getAdminErrorMessage } from "../util/adminUtils";
import { updateDatabaseDescription } from "../util/databaseUtils";

const props = defineProps<{
  databaseId: string;
  databaseDescription: string;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits<{
  updated: [];
}>();

const description = ref("");
const errorMessage = ref("");
const saving = ref(false);

watch(visible, (isVisible) => {
  if (isVisible) {
    description.value = props.databaseDescription;
    errorMessage.value = "";
  }
});

async function save() {
  saving.value = true;
  errorMessage.value = "";
  try {
    await updateDatabaseDescription(props.databaseId, description.value);
    visible.value = false;
    emit("updated");
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(error, "Error updating database");
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    title="Edit database"
    :subtitle="databaseId"
    max-width="max-w-3xl"
    size="medium"
  >
    <div class="p-8 flex flex-col gap-8">
      <FormError
        v-if="errorMessage"
        id="edit-database-error"
        :message="errorMessage"
        :showPrevNextButtons="false"
      />
      <Field
        id="edit-database-description"
        v-model="description"
        type="TEXT"
        label="Description"
        :disabled="saving"
      />
    </div>

    <template #footer>
      <menu class="flex items-center justify-end gap-4 h-modal-footer">
        <Button type="secondary" :disabled="saving" @click="visible = false">
          Cancel
        </Button>
        <Button type="primary" :disabled="saving" @click="save">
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
