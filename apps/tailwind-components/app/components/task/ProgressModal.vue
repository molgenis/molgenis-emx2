<script setup lang="ts">
import { watch } from "vue";
import type { Task } from "../../../../metadata-utils/src/types";
import BaseIcon from "../BaseIcon.vue";
import Button from "../Button.vue";
import Message from "../Message.vue";
import Modal from "../Modal.vue";
import TaskProgress from "./Progress.vue";

withDefaults(
  defineProps<{
    id?: string;
    title?: string;
    task: Task | null;
    done: boolean;
    loadingText?: string;
    error?: string | null;
    warning?: string | null;
    success?: string | null;
  }>(),
  {
    id: "task-progress-modal",
    title: "Progress",
    loadingText: "Waiting for the task to start...",
  }
);

const visible = defineModel<boolean>("visible", { default: false });

const emit = defineEmits<{ closed: [] }>();

watch(visible, (isVisible) => {
  if (!isVisible) {
    emit("closed");
  }
});
</script>

<template>
  <Modal
    :id="id"
    v-model:visible="visible"
    :title="title"
    max-width="max-w-3xl"
  >
    <div class="flex flex-col gap-4 p-8 text-title-contrast">
      <Message v-if="error" :id="`${id}-error`" invalid>{{ error }}</Message>
      <Message v-if="warning" :id="`${id}-warning`">{{ warning }}</Message>
      <Message v-if="success" :id="`${id}-success`" valid>
        {{ success }}
      </Message>
      <ul v-if="task" class="list-none">
        <TaskProgress :task="task" />
      </ul>
      <div v-else-if="!done" class="flex items-center gap-3" role="status">
        <BaseIcon name="progress-activity" class="animate-spin" />
        <span>{{ loadingText }}</span>
      </div>
    </div>
    <template #footer>
      <menu class="flex items-center justify-end h-modal-footer">
        <Button
          type="primary"
          size="small"
          :label="done ? 'Done' : 'Close'"
          @click="visible = false"
        />
      </menu>
    </template>
  </Modal>
</template>
