<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import type { Task } from "../../../metadata-utils/src/types";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Message from "../../../tailwind-components/app/components/Message.vue";
import TaskProgressModal from "../../../tailwind-components/app/components/task/ProgressModal.vue";
import Hyperlink from "../../../tailwind-components/app/components/text/Hyperlink.vue";
import { useTask } from "../../../tailwind-components/app/composables/useTask";
import type { CreatedDatabase } from "../interfaces/interfaces";
import { getAdminErrorMessage } from "../util/adminUtils";

const SERVER_API_PATH = "api";

const props = defineProps<{
  database: CreatedDatabase;
}>();

const emit = defineEmits<{
  finished: [];
  dismiss: [];
}>();

const progressVisible = ref(!!props.database.taskId);
const done = ref(!props.database.taskId);
const task = ref<Task | null>(null);
const monitorError = ref<string | null>(null);
let stopMonitor: (() => void) | null = null;

const failed = computed(
  () =>
    !!monitorError.value ||
    task.value?.status === "ERROR" ||
    task.value?.status === "CANCELLED"
);

const progressError = computed(() => {
  if (monitorError.value) {
    return `Could not follow the creation of database '${props.database.name}': ${monitorError.value}`;
  }
  return failed.value
    ? `Database '${props.database.name}' could not be created. See the steps below for details.`
    : null;
});

const progressSuccess = computed(() =>
  done.value && !failed.value
    ? `Database '${props.database.name}' has been created.`
    : null
);

onMounted(() => {
  if (props.database.taskId) {
    monitorCreation(props.database.taskId);
  } else {
    emit("finished");
  }
});

onBeforeUnmount(() => stopMonitor?.());

async function monitorCreation(taskId: string) {
  const { stop, finished } = useTask(SERVER_API_PATH, taskId).monitor(task);
  stopMonitor = stop;
  try {
    await finished;
  } catch (error) {
    monitorError.value = getAdminErrorMessage(
      error,
      "the server could not be reached"
    );
  } finally {
    done.value = true;
    emit("finished");
  }
}
</script>

<template>
  <div>
    <TaskProgressModal
      id="create-database-progress"
      v-model:visible="progressVisible"
      :title="`Create ${database.name}`"
      :task="task"
      :done="done"
      :error="progressError"
      :success="progressSuccess"
    />

    <div role="status">
      <Message
        id="create-database-status"
        :valid="done && !failed"
        :invalid="failed"
      >
        <span v-if="!done" class="grow ml-2">
          Creating database {{ database.name }}.
        </span>
        <span v-else-if="monitorError" class="grow ml-2">
          {{ progressError }}
        </span>
        <span v-else-if="failed" class="grow ml-2">
          Creating database {{ database.name }} failed.
        </span>
        <span v-else class="grow ml-2">
          Database
          <Hyperlink
            type="nuxt"
            :to="`/${database.name}`"
            :label="database.name"
          />
          has been created.
          <template v-if="!database.taskId">
            Continue to
            <Hyperlink
              type="static"
              :to="`/${database.name}/schema/`"
              label="edit its schema"
            />
            or
            <Hyperlink
              type="nuxt"
              :to="`/${database.name}/updownload`"
              label="upload files"
            />.
          </template>
        </span>
        <div class="flex items-center gap-2">
          <Button
            v-if="database.taskId"
            type="outline"
            size="tiny"
            :label="done ? 'Show details' : 'Show progress'"
            @click="progressVisible = true"
          />
          <div v-if="done" class="[&_button]:text-current">
            <Button
              type="inline"
              size="tiny"
              icon="cross"
              iconOnly
              label="Dismiss"
              @click="emit('dismiss')"
            />
          </div>
        </div>
      </Message>
    </div>
  </div>
</template>
