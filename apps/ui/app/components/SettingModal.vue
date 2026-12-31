<script setup lang="ts">
import { computed, ref, useTemplateRef, watch } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import DefinitionList from "../../../tailwind-components/app/components/DefinitionList.vue";
import DefinitionListDefinition from "../../../tailwind-components/app/components/DefinitionListDefinition.vue";
import DefinitionListTerm from "../../../tailwind-components/app/components/DefinitionListTerm.vue";
import Field from "../../../tailwind-components/app/components/Field.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import type {
  SettingsRow,
  SettingModalMode,
} from "../interfaces/interfaces.ts";
import { getAdminErrorMessage } from "../util/adminUtils";
import { getSettingKeyError, saveSetting } from "../util/settingsUtils";

const props = defineProps<{
  mode: SettingModalMode;
  existingKeys: string[];
  /** leave out for a system setting */
  schemaId?: string;
  /** the setting to view or edit, leave out to create a new setting */
  setting?: SettingsRow;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits<{
  saved: [];
}>();

const TITLES: Record<SettingModalMode, string> = {
  create: "Create setting",
  edit: "Edit setting",
  view: "View setting",
};

const currentMode = ref<SettingModalMode>(props.mode);
const isEditing = computed(() => currentMode.value === "edit");
const copyMessage = ref("");
const settingKey = ref(props.setting?.key ?? "");
const settingValue = ref(props.setting?.value ?? "");
const errorMessage = ref("");
const saving = ref(false);

const keyToSave = computed(() => props.setting?.key ?? settingKey.value.trim());
const keyError = computed(() =>
  isEditing.value ? "" : getSettingKeyError(keyToSave.value, props.existingKeys)
);
const canSave = computed(
  () => !!keyToSave.value && !keyError.value && !saving.value
);

const valueField = useTemplateRef("valueField");

watch(
  valueField,
  (field) => {
    if (field && isEditing.value) {
      document.getElementById("setting-modal-value-input")?.focus();
    }
  },
  { flush: "post" }
);

function switchToEdit() {
  currentMode.value = "edit";
  errorMessage.value = "";
}

async function copyToClipboard(label: string, text: string) {
  copyMessage.value = "";
  errorMessage.value = "";
  try {
    await navigator.clipboard.writeText(text);
    copyMessage.value = `${label} copied to clipboard`;
  } catch {
    errorMessage.value = `Could not copy the ${label.toLowerCase()}. Your browser blocked access to the clipboard, select the text and copy it instead.`;
  }
}

async function save() {
  saving.value = true;
  errorMessage.value = "";
  try {
    await saveSetting(
      { key: keyToSave.value, value: settingValue.value },
      props.schemaId
    );
    visible.value = false;
    emit("saved");
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(error, "Error saving setting");
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    :title="TITLES[currentMode]"
    :subtitle="isEditing ? setting?.key : undefined"
    max-width="max-w-3xl"
    size="large"
  >
    <div class="p-8 flex flex-col gap-8">
      <FormError
        v-if="errorMessage"
        id="setting-modal-error"
        :message="errorMessage"
        :showPrevNextButtons="false"
      />
      <template v-if="currentMode === 'view' && setting">
        <DefinitionList
          v-for="{ label, text } in [
            { label: 'Key', text: setting.key },
            { label: 'Value', text: setting.value },
          ]"
          :key="label"
          small
          class="text-title-contrast"
        >
          <DefinitionListTerm>{{ label }}</DefinitionListTerm>
          <DefinitionListDefinition class="flex items-start gap-2">
            <span
              :id="`setting-modal-view-${label.toLowerCase()}`"
              class="min-w-0 pt-2 whitespace-pre-wrap break-words"
              >{{ text }}</span
            >
            <Button
              :id="`copy-setting-${label.toLowerCase()}`"
              class="shrink-0"
              type="text"
              size="small"
              icon="copy"
              :label="`Copy ${label.toLowerCase()}`"
              @click="copyToClipboard(label, text)"
            />
          </DefinitionListDefinition>
        </DefinitionList>
      </template>

      <template v-else>
        <Field
          v-if="!isEditing"
          id="setting-modal-key"
          v-model="settingKey"
          type="STRING"
          label="Key"
          :disabled="saving"
          required
          :invalid="!!keyError"
          :errorMessage="keyError"
        />
        <Field
          id="setting-modal-value"
          ref="valueField"
          v-model="settingValue"
          type="TEXT"
          label="Value"
          :disabled="saving"
        />
      </template>
    </div>

    <template #footer>
      <menu
        v-if="currentMode === 'view'"
        class="flex items-center justify-end gap-4 h-modal-footer"
      >
        <p role="status" class="mr-auto text-title-contrast">
          {{ copyMessage }}
        </p>
        <Button type="secondary" @click="visible = false">Close</Button>
        <Button type="primary" icon="edit" @click="switchToEdit">
          Edit value
        </Button>
      </menu>
      <menu v-else class="flex items-center justify-end gap-4 h-modal-footer">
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
