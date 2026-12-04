<script setup lang="ts">
import { computed, ref } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Field from "../../../tailwind-components/app/components/Field.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import useAdminSettings from "../composables/useAdminSettings.ts";
import {
  isValidPassword,
  getAdminErrorMessage,
  getPasswordError,
  getRepeatPasswordError,
} from "../util/adminUtils";
import PasswordField from "./PasswordField.vue";

const visible = defineModel<boolean>("visible", {
  required: true,
});

const adminSettings = await useAdminSettings();

const username = ref("");
const password = ref("");
const password2 = ref("");
const errorMessage = ref("");
const saving = ref(false);

const trimmedUsername = computed(() => username.value.trim());

const usernameError = computed(() =>
  adminSettings.users.some((user) => user.email === trimmedUsername.value)
    ? `User '${trimmedUsername.value}' already exists`
    : ""
);
const passwordErrorMessage = computed(() => getPasswordError(password.value));
const repeatPasswordErrorMessage = computed(() =>
  getRepeatPasswordError(password.value, password2.value)
);

const canSave = computed(
  () =>
    !!trimmedUsername.value &&
    !usernameError.value &&
    isValidPassword(password.value, password2.value) &&
    !saving.value
);

async function save() {
  if (!canSave.value) {
    return;
  }
  saving.value = true;
  errorMessage.value = "";
  try {
    await adminSettings.addUser(trimmedUsername.value, password.value);
    visible.value = false;
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(error, "Error creating user");
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <Modal v-model:visible="visible" title="Create user" max-width="max-w-9/10">
    <div class="h-full overflow-y-auto p-12.5">
      <FormError
        v-if="errorMessage"
        id="new-user-modal-error"
        class="mb-8"
        :message="errorMessage"
        :show-prev-next-buttons="false"
      />

      <Field
        id="new-user-modal-username"
        class="pb-8"
        type="STRING"
        label="Username"
        placeholder="Enter a username"
        required
        v-model="username"
        :invalid="!!usernameError"
        :errorMessage="usernameError"
      />
      <PasswordField
        id="new-user-modal-password"
        class="pb-8"
        label="Password"
        autocomplete="new-password"
        required
        v-model="password"
        :errorMessage="passwordErrorMessage"
      />
      <PasswordField
        id="new-user-modal-password-repeat"
        label="Repeat password"
        autocomplete="new-password"
        required
        v-model="password2"
        :errorMessage="repeatPasswordErrorMessage"
      />
    </div>

    <template #footer>
      <div class="flex w-full justify-end items-center flex-none">
        <menu class="flex items-center justify-end h-modal-footer">
          <div class="flex gap-4">
            <Button
              id="new-user-modal-cancel"
              type="secondary"
              :disabled="saving"
              @click="visible = false"
            >
              Cancel
            </Button>
            <Button
              id="new-user-modal-save"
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
