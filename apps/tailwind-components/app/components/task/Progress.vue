<script setup lang="ts">
import { computed } from "vue";
import type { ITask, TaskStatus } from "../../../../metadata-utils/src/types";
import BaseIcon from "../BaseIcon.vue";

defineOptions({ name: "TaskProgress" });

const props = defineProps<{
  task: ITask;
}>();

const STATUS_ICON: Partial<Record<TaskStatus, string>> = {
  RUNNING: "progress-activity",
  COMPLETED: "check",
  SKIPPED: "check",
  ERROR: "cross",
  CANCELLED: "cross",
  WARNING: "exclamation",
  WAITING: "schedule",
};

const STATUS_CLASS: Partial<Record<TaskStatus, string>> = {
  COMPLETED: "text-valid",
  ERROR: "text-invalid",
  CANCELLED: "text-invalid",
  SKIPPED: "text-disabled",
};

const icon = computed(() => STATUS_ICON[props.task.status] ?? "info");
const statusClass = computed(
  () => STATUS_CLASS[props.task.status] ?? "text-title-contrast"
);
</script>

<template>
  <ul class="list-none">
    <li>
      <div class="flex items-start gap-2 py-0.5" :class="statusClass">
        <BaseIcon
          :name="icon"
          :width="18"
          class="flex-none mt-0.5"
          :class="{ 'animate-spin': task.status === 'RUNNING' }"
        />
        <span class="sr-only">{{ task.status.toLowerCase() }}:</span>
        <span>{{ task.description }}</span>
      </div>
      <div v-if="task.subTasks?.length" class="pl-6">
        <TaskProgress
          v-for="(subTask, index) in task.subTasks"
          :key="subTask.id ?? index"
          :task="subTask"
        />
      </div>
    </li>
  </ul>
</template>
