<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import type { Task, TaskStatus } from "../../../metadata-utils/src/types";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import Message from "../../../tailwind-components/app/components/Message.vue";
import TaskProgress from "../../../tailwind-components/app/components/task/Progress.vue";
import { useTask } from "../../../tailwind-components/app/composables/useTask";
import { getAdminErrorMessage } from "../util/adminUtils";
import {
  endActiveSteps,
  isActiveStatus,
  SYSTEM_SCHEMA,
} from "../util/taskUtils";

const props = defineProps<{
  taskId: string;
  /** the status of a job that is known to have ended, whatever its log says */
  endedStatus?: TaskStatus;
}>();

const emit = defineEmits<{
  finished: [];
}>();

const task = ref<Task | null>(null);
const errorMessage = ref("");

const { monitor } = useTask(SYSTEM_SCHEMA, props.taskId);
let stopMonitor: (() => void) | null = null;
let stopped = false;

const isInterrupted = computed(
  () => !!props.endedStatus && !!task.value && isActiveStatus(task.value.status)
);
const shownTask = computed(() =>
  task.value && props.endedStatus
    ? endActiveSteps(task.value, props.endedStatus)
    : task.value
);

watch(isInterrupted, (interrupted) => interrupted && stop(), { flush: "sync" });

onMounted(startMonitor);
onBeforeUnmount(stop);

async function startMonitor() {
  const { stop, finished } = monitor(task);
  stopMonitor = stop;
  try {
    await finished;
    emit("finished");
  } catch (error) {
    if (!stopped) {
      errorMessage.value = getAdminErrorMessage(
        error,
        "The output of this job could not be loaded."
      );
    }
  }
}

function stop() {
  stopped = true;
  stopMonitor?.();
}
</script>

<template>
  <div class="flex flex-col gap-4 text-title-contrast">
    <Message v-if="errorMessage" id="task-output-error" invalid>
      <span class="ml-2">{{ errorMessage }}</span>
    </Message>
    <Message v-if="isInterrupted" id="task-output-interrupted">
      This job was interrupted, for example by a restart of the server. Below is
      its last known progress.
    </Message>
    <ul v-if="shownTask" class="list-none break-words">
      <TaskProgress :task="shownTask" />
    </ul>
    <div
      v-else-if="!errorMessage"
      class="flex items-center gap-3"
      role="status"
    >
      <BaseIcon name="progress-activity" class="animate-spin" />
      <span>Loading output...</span>
    </div>
  </div>
</template>
