<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from "vue";
import type { Task } from "../../../../metadata-utils/src/types";
import TaskProgress from "../../components/task/Progress.vue";
import Button from "../../components/Button.vue";
import TaskProgressModal from "../../components/task/ProgressModal.vue";

const allStatuses: Task = {
  description: "Import file 'pet store.xlsx' into schema 'pet store'",
  status: "ERROR",
  subTasks: [
    { description: "Waiting to start", status: "WAITING" },
    { description: "Busy importing", status: "RUNNING" },
    {
      description: "Imported 12 rows into table Category",
      status: "COMPLETED",
    },
    { description: "No data for table Tag", status: "SKIPPED" },
    { description: "Column 'colour' is unknown, ignored", status: "WARNING" },
    { description: "Import of table Pet failed", status: "ERROR" },
    { description: "Import was cancelled", status: "CANCELLED" },
  ],
};

const steps = ["Category", "Tag", "Pet", "Order", "User"];

function createSimulatedTask(): Task {
  return {
    description: "Import file 'pet store.zip'",
    status: "RUNNING",
    subTasks: [
      {
        description: "Import metadata",
        status: "RUNNING",
        subTasks: [],
      },
      {
        description: "Import data",
        status: "WAITING",
        subTasks: steps.map((table) => ({
          description: `Import table ${table}`,
          status: "WAITING",
        })),
      },
    ],
  };
}

const simulatedTask = ref<Task | null>(null);
const modalVisible = ref(false);
const simulationDone = computed(
  () => simulatedTask.value?.status === "COMPLETED"
);

function startSimulationInModal() {
  simulatedTask.value = null;
  modalVisible.value = true;
  setTimeout(startSimulation, 1000);
}
let intervalId: ReturnType<typeof setInterval> | null = null;

function startSimulation() {
  stopSimulation();
  simulatedTask.value = createSimulatedTask();
  let tick = 0;
  intervalId = setInterval(() => {
    advanceSimulation(tick++);
  }, 700);
}

function advanceSimulation(tick: number) {
  const task = simulatedTask.value;
  if (!task?.subTasks) return;
  const [metadata, data] = task.subTasks as [Task, Task];
  if (tick === 0) {
    metadata.subTasks?.push({
      description: "Created 5 tables",
      status: "COMPLETED",
    });
    metadata.status = "COMPLETED";
    data.status = "RUNNING";
    return;
  }
  const tables = data.subTasks ?? [];
  const current = tables[tick - 1];
  if (current) {
    current.status = tick === 2 ? "SKIPPED" : "COMPLETED";
    current.description += tick === 2 ? ": no data" : `: ${tick * 7} rows`;
    const next = tables[tick];
    if (next) next.status = "RUNNING";
    return;
  }
  data.status = "COMPLETED";
  task.status = "COMPLETED";
  task.description = "Imported file 'pet store.zip' successfully";
  stopSimulation();
}

function stopSimulation() {
  if (intervalId) clearInterval(intervalId);
  intervalId = null;
}

onBeforeUnmount(stopSimulation);
</script>

<template>
  <div class="flex flex-col gap-8">
    <section>
      <h3 class="text-heading-lg mb-2">All statuses</h3>
      <ul class="list-none">
        <TaskProgress :task="allStatuses" />
      </ul>
    </section>

    <section>
      <h3 class="text-heading-lg mb-2">Simulated import</h3>
      <Button
        type="outline"
        size="small"
        icon="playArrow"
        label="Start import"
        class="mb-4"
        @click="startSimulation"
      />
      <ul v-if="simulatedTask && !modalVisible" class="list-none">
        <TaskProgress :task="simulatedTask" />
      </ul>
    </section>

    <section>
      <h3 class="text-heading-lg mb-2">Simulated import in a modal</h3>
      <Button
        type="outline"
        size="small"
        icon="playArrow"
        label="Start import in modal"
        @click="startSimulationInModal"
      />
      <TaskProgressModal
        v-model:visible="modalVisible"
        title="Import pet store.zip"
        :task="simulatedTask"
        :done="simulationDone"
        loading-text="Uploading file..."
        :success="simulationDone ? 'Import completed' : null"
        @closed="stopSimulation"
      />
    </section>
  </div>
</template>
