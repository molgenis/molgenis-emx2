<script setup lang="ts">
import { computed } from "vue";
import type { IRow } from "../../../metadata-utils/src/types";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Modal from "../../../tailwind-components/app/components/Modal.vue";
import { getEndedStatus } from "../util/taskUtils";
import TaskOutput from "./TaskOutput.vue";

const props = defineProps<{
  /** a row of the Jobs table */
  job: IRow;
}>();

const visible = defineModel<boolean>("visible", {
  required: true,
});

const emit = defineEmits<{
  /** the job was still active in the table, and has ended since */
  finished: [];
}>();

const endedStatus = computed(() => getEndedStatus(props.job));

function handleFinished() {
  if (!endedStatus.value) {
    emit("finished");
  }
}
</script>

<template>
  <Modal v-model:visible="visible" title="Job details" max-width="max-w-3xl">
    <TaskOutput
      class="p-8"
      :taskId="String(job.id)"
      :endedStatus="endedStatus"
      @finished="handleFinished"
    />

    <template #footer>
      <menu class="flex items-center justify-end h-modal-footer">
        <Button type="secondary" @click="visible = false">Close</Button>
      </menu>
    </template>
  </Modal>
</template>
