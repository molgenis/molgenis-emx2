import { ref, watch, type Ref } from "vue";
import type { Task, TaskStatus } from "../../../metadata-utils/src/types";

interface TaskPollingResponse {
  status: TaskStatus;
  description?: string;
  subTasks?: TaskPollingResponse[];
}

export const useTask = (schemaId: string, taskId: string) => {
  async function pollStatus(
    status: Ref<TaskStatus>,
    interval: number = 2000
  ): Promise<TaskPollingResponse> {
    const task = ref<Task | null>(null);
    const stopSyncingStatus = watch(
      task,
      (current) => {
        if (current) status.value = current.status;
      },
      { flush: "sync" }
    );
    try {
      const finalTask = await monitor(task, interval).finished;
      if (!FINAL_STATUSES.includes(finalTask.status)) {
        throw new Error(`Task failed with status: ${finalTask.status}`);
      }
      return { status: finalTask.status, description: finalTask.description };
    } catch (error) {
      if (!task.value) status.value = "UNKNOWN";
      throw error;
    } finally {
      stopSyncingStatus();
    }
  }

  function monitor(
    task: Ref<Task | null>,
    interval: number = 500
  ): { stop: () => void; finished: Promise<Task> } {
    let timeoutId: ReturnType<typeof setTimeout> | null = null;
    let stopped = false;
    let rejectFinished: (reason: Error) => void = () => {};

    const finished = new Promise<Task>((resolve, reject) => {
      rejectFinished = reject;
      const fetchTask = async () => {
        if (stopped) return;
        try {
          const response = await $fetch<{ data: { _tasks: Task[] } }>(
            `/${schemaId}/graphql`,
            {
              method: "POST",
              body: {
                query: `query { _tasks(id:"${taskId}") ${taskTreeFields} }`,
              },
            }
          );
          if (stopped) return;
          const current = response.data._tasks[0];
          if (!current?.status) {
            reject(new Error(`Task with id '${taskId}' not found`));
            return;
          }
          task.value = current;
          if (ACTIVE_STATUSES.includes(current.status)) {
            timeoutId = setTimeout(fetchTask, interval);
          } else {
            resolve(current);
          }
        } catch (error) {
          reject(error);
        }
      };
      fetchTask();
    });

    function stop() {
      stopped = true;
      if (timeoutId) clearTimeout(timeoutId);
      rejectFinished(new Error(`Stopped monitoring task '${taskId}'`));
    }

    return { stop, finished };
  }

  return {
    pollStatus,
    monitor,
  };
};

const ACTIVE_STATUSES: TaskStatus[] = ["WAITING", "RUNNING"];
const FINAL_STATUSES: TaskStatus[] = ["COMPLETED", "ERROR", "CANCELLED"];

const taskTreeFields = buildTaskTreeFields(5);

function buildTaskTreeFields(depth: number): string {
  const subTasks =
    depth > 1 ? `, subTasks ${buildTaskTreeFields(depth - 1)}` : "";
  return `{ id, description, status${subTasks} }`;
}
