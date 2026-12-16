import { beforeEach, afterEach, describe, expect, test, vi } from "vitest";
import { ref } from "vue";
import type { Task, TaskStatus } from "../../../../metadata-utils/src/types";
import { useTask } from "../../../app/composables/useTask";

describe("useTask", () => {
  const fetchMock = vi.fn();

  beforeEach(() => {
    vi.clearAllMocks();
    vi.stubGlobal("$fetch", fetchMock);
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  test("resolves immediately when API returns completed", async () => {
    fetchMock.mockResolvedValueOnce({
      data: { _tasks: [{ status: "COMPLETED", description: "done" }] },
    });

    const status = ref<TaskStatus>("RUNNING");
    const { pollStatus } = useTask("demo", "task-1");

    await expect(pollStatus(status)).resolves.toEqual({
      status: "COMPLETED",
      description: "done",
    });
    expect(status.value).toBe("COMPLETED");
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const fetchArgs = fetchMock.mock.calls[0];
    expect(fetchArgs?.[0]).toBe("/demo/graphql");
    expect(fetchArgs?.[1]).toMatchObject({
      method: "POST",
    });

    const query = fetchArgs?.[1]?.body?.query;
    expect(query).toContain('_tasks(id:"task-1")');
    expect(query).toContain("id, description, status");
    expect(query).toContain("subTasks");
  });

  test("keeps polling until API returns completed", async () => {
    vi.useFakeTimers();
    fetchMock
      .mockResolvedValueOnce({ data: { _tasks: [{ status: "RUNNING" }] } })
      .mockResolvedValueOnce({
        data: { _tasks: [{ status: "COMPLETED", description: "done" }] },
      });

    const status = ref<TaskStatus>("RUNNING");
    const { pollStatus } = useTask("demo", "task-2");

    const resultPromise = pollStatus(status, 1000);
    await Promise.resolve();

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(status.value).toBe("RUNNING");

    await vi.advanceTimersByTimeAsync(1000);

    await expect(resultPromise).resolves.toEqual({
      status: "COMPLETED",
      description: "done",
    });
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(status.value).toBe("COMPLETED");
  });

  test("rejects and sets status to UNKNOWN when response has no task status", async () => {
    fetchMock.mockResolvedValueOnce({
      data: { _tasks: [] },
    });

    const status = ref<TaskStatus>("RUNNING");
    const { pollStatus } = useTask("demo", "task-3");

    await expect(pollStatus(status)).rejects.toThrow(
      "Task with id 'task-3' not found"
    );
    expect(status.value).toBe("UNKNOWN");
  });

  test("rejects when task ends with a status that is not final", async () => {
    fetchMock.mockResolvedValueOnce({
      data: { _tasks: [{ status: "WARNING" }] },
    });

    const status = ref<TaskStatus>("RUNNING");
    const { pollStatus } = useTask("demo", "task-6");

    await expect(pollStatus(status)).rejects.toThrow(
      "Task failed with status: WARNING"
    );
    expect(status.value).toBe("WARNING");
  });

  test("resolves when API returns terminal error status", async () => {
    fetchMock.mockResolvedValueOnce({
      data: { _tasks: [{ status: "ERROR" }] },
    });

    const status = ref<TaskStatus>("WAITING");
    const { pollStatus } = useTask("demo", "task-5");

    await expect(pollStatus(status)).resolves.toEqual({
      status: "ERROR",
      description: undefined,
    });
    expect(status.value).toBe("ERROR");
  });

  test("rejects when fetch fails", async () => {
    fetchMock.mockRejectedValueOnce(new Error("network error"));

    const status = ref<TaskStatus>("RUNNING");
    const { pollStatus } = useTask("demo", "task-4");

    await expect(pollStatus(status)).rejects.toThrow("network error");
  });

  describe("monitor", () => {
    test("updates the task until it is no longer active", async () => {
      vi.useFakeTimers();
      const running: Task = {
        description: "Import",
        status: "RUNNING",
        subTasks: [{ description: "Import table Pet", status: "RUNNING" }],
      };
      const completed: Task = {
        description: "Import",
        status: "COMPLETED",
        subTasks: [{ description: "Import table Pet", status: "COMPLETED" }],
      };
      fetchMock
        .mockResolvedValueOnce({ data: { _tasks: [running] } })
        .mockResolvedValueOnce({ data: { _tasks: [completed] } });

      const task = ref<Task | null>(null);
      const { finished } = useTask("demo", "task-7").monitor(task, 500);
      await vi.advanceTimersByTimeAsync(0);

      expect(task.value).toEqual(running);

      await vi.advanceTimersByTimeAsync(500);

      await expect(finished).resolves.toEqual(completed);
      expect(task.value).toEqual(completed);
      expect(fetchMock).toHaveBeenCalledTimes(2);
    });

    test.each<TaskStatus>(["SKIPPED", "WARNING", "UNKNOWN"])(
      "stops polling when the task ends as %s",
      async (endStatus) => {
        vi.useFakeTimers();
        fetchMock.mockResolvedValueOnce({
          data: { _tasks: [{ description: "Import", status: endStatus }] },
        });

        const task = ref<Task | null>(null);
        const { finished } = useTask("demo", "task-8").monitor(task, 500);

        await expect(finished).resolves.toMatchObject({ status: endStatus });
        await vi.advanceTimersByTimeAsync(5000);
        expect(fetchMock).toHaveBeenCalledTimes(1);
      }
    );

    test("rejects when the task is not found", async () => {
      fetchMock.mockResolvedValueOnce({ data: { _tasks: [] } });

      const task = ref<Task | null>(null);
      const { finished } = useTask("demo", "task-9").monitor(task);

      await expect(finished).rejects.toThrow("Task with id 'task-9' not found");
    });

    test("stop ends polling and rejects the finished promise", async () => {
      vi.useFakeTimers();
      fetchMock.mockResolvedValue({
        data: { _tasks: [{ description: "Import", status: "RUNNING" }] },
      });

      const task = ref<Task | null>(null);
      const { stop, finished } = useTask("demo", "task-10").monitor(task, 500);
      await vi.advanceTimersByTimeAsync(0);
      stop();

      await expect(finished).rejects.toThrow(
        "Stopped monitoring task 'task-10'"
      );
      await vi.advanceTimersByTimeAsync(5000);
      expect(fetchMock).toHaveBeenCalledTimes(1);
    });
  });
});
