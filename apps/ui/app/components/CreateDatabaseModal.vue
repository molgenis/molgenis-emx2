<script setup lang="ts">
import { computed, ref, watch } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Field from "../../../tailwind-components/app/components/Field.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import type { CreatedDatabase } from "../interfaces/interfaces";
import { getAdminErrorMessage } from "../util/adminUtils";
import {
  createDatabase,
  DATABASE_TEMPLATES,
  getDatabaseNameError,
} from "../util/databaseUtils";

const props = defineProps<{
  existingNames: string[];
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits<{
  created: [database: CreatedDatabase];
}>();

const name = ref("");
const description = ref("");
const template = ref<string | null>(null);
const includeDemoData = ref(false);
const errorMessage = ref("");
const saving = ref(false);

const trimmedName = computed(() => name.value.trim());
const nameError = computed(() =>
  getDatabaseNameError(trimmedName.value, props.existingNames)
);
const canCreate = computed(
  () => !!trimmedName.value && !nameError.value && !saving.value
);

watch(visible, (isVisible) => {
  if (isVisible) {
    resetForm();
  }
});

watch(template, (newTemplate) => {
  if (!newTemplate) {
    includeDemoData.value = false;
  }
});

function resetForm() {
  name.value = "";
  description.value = "";
  template.value = null;
  includeDemoData.value = false;
  errorMessage.value = "";
}

async function create() {
  if (!canCreate.value) {
    return;
  }
  saving.value = true;
  errorMessage.value = "";
  try {
    const created = await createDatabase({
      name: trimmedName.value,
      description: description.value,
      template: template.value,
      includeDemoData: includeDemoData.value,
    });
    visible.value = false;
    emit("created", created);
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(error, "Error creating database");
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    title="Create database"
    max-width="max-w-3xl"
  >
    <div class="surface-content p-8 flex flex-col gap-8">
      <FormError
        v-if="errorMessage"
        id="create-database-error"
        :message="errorMessage"
        :showPrevNextButtons="false"
      />
      <Field
        id="create-database-name"
        v-model="name"
        type="STRING"
        label="Name"
        required
        :disabled="saving"
        :invalid="!!nameError"
        :errorMessage="nameError"
      />
      <Field
        id="create-database-template"
        v-model="template"
        type="ENUM"
        label="Template"
        description="Start from an existing database template"
        :allowedValues="DATABASE_TEMPLATES"
        :disabled="saving"
      />
      <Field
        v-if="template"
        id="create-database-demo-data"
        v-model="includeDemoData"
        type="BOOL"
        label="Include demo data"
        description="Load the example data of the template"
        align="horizontal"
        :showClearButton="false"
        :disabled="saving"
      />
      <Field
        id="create-database-description"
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
        <Button type="primary" :disabled="!canCreate" @click="create">
          Create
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
