import { describe, expect, it } from "vitest";
import type { Task } from "../../../metadata-utils/src/types";
import {
  endActiveSteps,
  getEndedStatus,
  isRunningJob,
} from "../../app/util/taskUtils";

describe("getEndedStatus", () => {
  it.each(["COMPLETED", "ERROR", "CANCELLED"])("returns %s", (name) => {
    expect(getEndedStatus({ status: { name } })).toBe(name);
  });

  it.each(["WAITING", "RUNNING"])("returns nothing for %s", (name) => {
    expect(getEndedStatus({ status: { name } })).toBeUndefined();
  });

  it("returns nothing for a job without a status", () => {
    expect(getEndedStatus({})).toBeUndefined();
  });
});

describe("isRunningJob", () => {
  it.each([
    ["RUNNING", true],
    ["WAITING", false],
    ["COMPLETED", false],
  ])("for %s returns %s", (name, expected) => {
    expect(isRunningJob({ status: { name } })).toBe(expected);
  });
});

describe("endActiveSteps", () => {
  it("ends the active steps on every level and keeps the others", () => {
    const task: Task = {
      description: "import",
      status: "RUNNING",
      subTasks: [
        { description: "metadata", status: "COMPLETED" },
        {
          description: "data",
          status: "RUNNING",
          subTasks: [{ description: "Pet", status: "WAITING" }],
        },
      ],
    };

    expect(endActiveSteps(task, "ERROR")).toEqual({
      description: "import",
      status: "ERROR",
      subTasks: [
        { description: "metadata", status: "COMPLETED", subTasks: undefined },
        {
          description: "data",
          status: "ERROR",
          subTasks: [
            { description: "Pet", status: "ERROR", subTasks: undefined },
          ],
        },
      ],
    });
  });
});
