<script setup lang="ts">
import { FetchError } from "ofetch";
import { ref, shallowRef } from "vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Field from "../../../tailwind-components/app/components/Field.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import InputFile from "../../../tailwind-components/app/components/input/File.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import type { IFile } from "../../../tailwind-components/types/types";
import { errorToMessage } from "../../../tailwind-components/app/utils/errorToMessage";
import { useOrder } from "../composables/useOrder";
import type { SubmittableState } from "../utils/order";

const props = defineProps<{
  user: string;
}>();

const visible = defineModel<boolean>("visible", { required: true });

const emit = defineEmits<{
  saved: [orderNumber: string, state: SubmittableState];
}>();

const { getDraft, save } = useOrder();
const draft = getDraft(props.user);

const projectNumber = ref(draft?.projectNumber ?? "");
const name = ref(draft?.name ?? "");
const applicationForm = shallowRef<IFile | File | null>(
  draft?.applicationForm ?? null
);
const projectNumberError = ref("");
const saveError = ref("");
const isSaving = ref(false);

/** The backend answers 404 when the user has no role in the database with the orders */
function toErrorMessage(error: unknown) {
  if (error instanceof FetchError && error.status === 404) {
    return "Your account does not have access to orders yet. Contact Lifelines to request access.";
  }
  return errorToMessage(error, "The order could not be saved. Try again.");
}

async function saveAs(state: SubmittableState) {
  const isMissing = state === "Submitted" && !projectNumber.value?.trim();
  projectNumberError.value = isMissing
    ? "Fill in the project number to submit the order"
    : "";
  if (isMissing) return;

  saveError.value = "";
  isSaving.value = true;
  try {
    const orderNumber = await save(
      {
        projectNumber: projectNumber.value ?? "",
        name: name.value ?? "",
        applicationForm:
          applicationForm.value instanceof File ? applicationForm.value : null,
      },
      state,
      props.user
    );
    visible.value = false;
    emit("saved", orderNumber, state);
  } catch (error) {
    saveError.value = toErrorMessage(error);
  } finally {
    isSaving.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    title="Submit order"
    :subtitle="draft ? `Draft ${draft.orderNumber}` : undefined"
    maxWidth="max-w-3xl"
    size="large"
  >
    <div class="p-8 flex flex-col gap-7.5">
      <FormError
        v-if="saveError"
        id="order-error"
        role="alert"
        :message="saveError"
        :showPrevNextButtons="false"
      />
      <Field
        id="order-project-number"
        v-model="projectNumber"
        type="STRING"
        label="Project number"
        description="The OV number"
        required
        :disabled="isSaving"
        :invalid="!!projectNumberError"
        :errorMessage="projectNumberError"
      />
      <Field
        id="order-label"
        v-model="name"
        type="STRING"
        label="Label"
        description="Optional label for ease of identification"
        :disabled="isSaving"
      />
      <div>
        <label
          for="order-application-form-file-input"
          class="text-title-contrast font-bold"
        >
          Application form
        </label>
        <p class="text-input-description text-body-sm">
          Word or text file to describe the request.
        </p>
        <InputFile
          id="order-application-form"
          v-model="applicationForm"
          :disabled="isSaving"
        />
      </div>
    </div>
    <template #footer>
      <menu class="flex items-center justify-end gap-4 h-modal-footer">
        <Button
          type="secondary"
          label="Cancel"
          :disabled="isSaving"
          @click="visible = false"
        />
        <Button
          type="tertiary"
          label="Save as draft"
          :disabled="isSaving"
          @click="saveAs('Draft')"
        />
        <Button
          type="primary"
          label="Submit"
          :disabled="isSaving"
          @click="saveAs('Submitted')"
        />
      </menu>
    </template>
  </Modal>
</template>
