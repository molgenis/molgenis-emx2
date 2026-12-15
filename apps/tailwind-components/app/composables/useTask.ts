import type { Ref } from "vue";
import type { ITask, TaskStatus } from "../../../metadata-utils/src/types";

const taskPollingFields =
  "{ id, description, status, subTasks { id, description, status } }";

interface TaskPollingResponse {
  status: TaskStatus;
  description?: string;
  subTasks?: TaskPollingResponse[];
}

export const useTask = (schemaId: string, taskId: string) => {
  function pollStatus(
    status: Ref<TaskStatus>,
    interval: number = 2000
  ): Promise<TaskPollingResponse> {
    return new Promise((resolve, reject) => {
      const checkStatus = async () => {
        try {
          const response = await $fetch(`/${schemaId}/graphql`, {
            method: "POST",
            body: {
              query: `query { _tasks(id:"${taskId}") ${taskPollingFields} }`,
            },
          });

          if (!response.data._tasks[0]?.status) {
            status.value = "UNKNOWN";
            reject(new Error("Task status not found"));
            return;
          } else {
            status.value = response.data._tasks[0].status;
          }

          if (
            status.value === "COMPLETED" ||
            status.value === "ERROR" ||
            status.value === "CANCELLED"
          ) {
            resolve({
              status: status.value,
              description: response.data._tasks[0].description,
            });
          } else if (status.value === "RUNNING" || status.value === "WAITING") {
            setTimeout(checkStatus, interval);
          } else {
            reject(new Error(`Task failed with status: ${status.value}`));
          }
        } catch (error) {
          reject(error);
        }
      };

      checkStatus();
    });
  }

  function monitor(
    task: Ref<ITask | null>,
    interval: number = 500
  ): { stop: () => void; finished: Promise<ITask> } {
    let timeoutId: ReturnType<typeof setTimeout> | null = null;
    let stopped = false;

    const finished = new Promise<ITask>((resolve, reject) => {
      const fetchTask = async () => {
        if (stopped) return;
        try {
          const response = await $fetch<{ data: { _tasks: ITask[] } }>(
            `/${schemaId}/graphql`,
            {
              method: "POST",
              body: {
                query: `query { _tasks(id:"${taskId}") ${taskTreeFields} }`,
              },
            }
          );
          const current = response.data._tasks[0];
          if (!current) {
            reject(new Error(`Task with id '${taskId}' not found`));
            return;
          }
          task.value = current;
          if (FINAL_STATUSES.includes(current.status)) {
            resolve(current);
          } else if (!stopped) {
            timeoutId = setTimeout(fetchTask, interval);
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
    }

    return { stop, finished };
  }

  return {
    pollStatus,
    monitor,
  };
};

const FINAL_STATUSES: TaskStatus[] = ["COMPLETED", "ERROR", "CANCELLED"];

const taskTreeFields = buildTaskTreeFields(5);

function buildTaskTreeFields(depth: number): string {
  const subTasks =
    depth > 1 ? `, subTasks ${buildTaskTreeFields(depth - 1)}` : "";
  return `{ id, description, status${subTasks} }`;
}
