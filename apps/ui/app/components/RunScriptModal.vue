<script setup lang="ts">
import { ref } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Field from "../../../tailwind-components/app/components/Field.vue";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import Hyperlink from "../../../tailwind-components/app/components/text/Hyperlink.vue";
import { getAdminErrorMessage } from "../util/adminUtils";
import { submitScript } from "../util/taskUtils";
import TaskOutput from "./TaskOutput.vue";

const props = defineProps<{
  scriptName: string;
  jobsPath: string;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const parameters = ref("");
const taskId = ref("");
const submitting = ref(false);
const errorMessage = ref("");

async function submit() {
  submitting.value = true;
  errorMessage.value = "";
  try {
    taskId.value = await submitScript(props.scriptName, parameters.value);
  } catch (error) {
    errorMessage.value = getAdminErrorMessage(error, "Error running script");
  } finally {
    submitting.value = false;
  }
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    title="Run script"
    :subtitle="scriptName"
    max-width="max-w-3xl"
  >
    <div v-if="taskId" class="p-8 flex flex-col gap-4 text-title-contrast">
      <TaskOutput :taskId="taskId" />
      <p>
        <Hyperlink type="nuxt" :to="jobsPath" label="View all jobs" />
      </p>
    </div>
    <form
      v-else
      id="run-script-form"
      class="p-8 flex flex-col gap-8"
      @submit.prevent="submit"
    >
      <FormError
        v-if="errorMessage"
        id="run-script-error"
        :message="errorMessage"
        :showPrevNextButtons="false"
      />
      <Field
        id="run-script-parameters"
        v-model="parameters"
        type="STRING"
        label="Parameters (optional)"
        :disabled="submitting"
      />
    </form>

    <template #footer>
      <menu class="flex items-center justify-end gap-4 h-modal-footer">
        <Button v-if="taskId" type="secondary" @click="visible = false">
          Close
        </Button>
        <template v-else>
          <Button
            type="secondary"
            :disabled="submitting"
            @click="visible = false"
          >
            Cancel
          </Button>
          <Button type="primary" :disabled="submitting" @click="submit">
            Submit
            <BaseIcon
              v-if="submitting"
              class="inline animate-spin"
              name="ProgressActivity"
            />
          </Button>
        </template>
      </menu>
    </template>
  </Modal>
</template>
