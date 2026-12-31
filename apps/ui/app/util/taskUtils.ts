import { $fetch } from "ofetch";
import type { IRow, Task, TaskStatus } from "../../../metadata-utils/src/types";

/** Scripts and jobs are shared by all schemas, they are stored in the system schema. */
export const SYSTEM_SCHEMA = "_SYSTEM_";

const ACTIVE_STATUSES: TaskStatus[] = ["WAITING", "RUNNING"];

export function isActiveStatus(status: TaskStatus): boolean {
  return ACTIVE_STATUSES.includes(status);
}

/** Starts the script and returns the id of the task that runs it. */
export async function submitScript(
  scriptName: string,
  parameters: string
): Promise<string> {
  const { id } = await $fetch<{ id: string }>(
    `/api/scripts/${encodeURIComponent(scriptName)}`,
    {
      method: "POST",
      body: parameters,
      headers: { "Content-Type": "text/plain" },
    }
  );
  return id;
}

export async function cancelJob(jobId: string) {
  await $fetch(`/api/tasks/${encodeURIComponent(jobId)}/cancel`, {
    method: "POST",
  });
}

export function isRunningJob(job: IRow): boolean {
  return getJobStatus(job) === "RUNNING";
}

function getJobStatus(job: IRow): TaskStatus | undefined {
  return (job.status as { name?: TaskStatus } | undefined)?.name;
}

/** The status of a row of the Jobs table, or undefined while the job can still change. */
export function getEndedStatus(job: IRow): TaskStatus | undefined {
  const status = getJobStatus(job);
  return status && !isActiveStatus(status) ? status : undefined;
}

/**
 * A server restart ends a job without updating its log, so the steps in the log stay active.
 * Returns the task with the given status for those steps.
 */
export function endActiveSteps(task: Task, endedStatus: TaskStatus): Task {
  return {
    ...task,
    status: isActiveStatus(task.status) ? endedStatus : task.status,
    subTasks: task.subTasks?.map((subTask) =>
      endActiveSteps(subTask, endedStatus)
    ),
  };
}
