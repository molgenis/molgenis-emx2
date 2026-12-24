<script setup lang="ts">
import { ref, shallowRef, watch } from "vue";
import type {
  columnValue,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import FormError from "../../../../tailwind-components/app/components/form/Error.vue";
import Form from "../../../../tailwind-components/app/components/form/Form.vue";
import FormRequiredInfoSection from "../../../../tailwind-components/app/components/form/RequiredInfoSection.vue";
import Legend from "../../../../tailwind-components/app/components/Legend.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import Modal from "../../../../tailwind-components/app/components/Modal.vue";
import useForm, {
  type UseForm,
} from "../../../../tailwind-components/app/composables/useForm";
import { getInitialFormValues } from "../../../../tailwind-components/app/utils/typeUtils";

const props = defineProps<{
  metadata: ITableMetaData;
}>();

const visible = defineModel<boolean>("visible", { default: false });

const formValues = ref<Record<string, columnValue>>({});
const form = shallowRef<UseForm>();
const checked = ref(false);

watch(
  visible,
  (isVisible) => {
    if (isVisible) {
      formValues.value = getInitialFormValues(props.metadata);
      form.value = useForm(props.metadata, formValues);
      checked.value = false;
    } else {
      form.value = undefined;
    }
  },
  { immediate: true }
);

function check() {
  checked.value = !!form.value?.isValid();
}

function close() {
  visible.value = false;
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    :title="`Preview form ${metadata.label}`"
    subtitle="Includes unsaved changes. Nothing you enter here is saved."
    maxWidth="max-w-9/10"
  >
    <div
      v-if="form"
      class="min-h-0 flex-1"
      :class="{
        'grid grid-cols-4 gap-1': form.showLegend.value,
        'overflow-y-auto': !form.showLegend.value,
      }"
    >
      <div
        v-if="form.showLegend.value"
        class="col-span-1 bg-form-legend overflow-y-auto min-h-0"
      >
        <Legend
          class="sticky top-0"
          :sections="form.sections.value"
          @goToSection="form.gotoSection"
        />
      </div>
      <Form class="col-span-3" :form="form" initializeAsInsert />
    </div>
    <FormError
      v-if="form?.errorMessage.value"
      :message="form.errorMessage.value"
      class="sticky mx-4 h-[62px] bottom-0"
      @error-prev="form.gotoPreviousError"
      @error-next="form.gotoNextError"
    />
    <template #footer>
      <div class="flex justify-between items-center gap-4 flex-none">
        <FormRequiredInfoSection
          :message="form?.requiredMessage.value ?? ''"
          @required-next="form?.gotoNextRequiredField"
          @required-prev="form?.gotoPreviousRequiredField"
        />
        <Message v-if="checked" id="form-preview-valid" valid role="status">
          <span class="ml-2">This record would be valid.</span>
        </Message>
        <menu class="flex items-center justify-end gap-4 h-modal-footer">
          <Button
            id="form-preview-check"
            type="outline"
            size="small"
            @click="check"
          >
            Check
          </Button>
          <Button
            id="form-preview-close"
            type="primary"
            size="small"
            @click="close"
          >
            Close
          </Button>
        </menu>
      </div>
    </template>
  </Modal>
</template>
