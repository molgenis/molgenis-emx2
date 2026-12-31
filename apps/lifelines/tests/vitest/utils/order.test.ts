import { describe, expect, it } from "vitest";
import {
  toCells,
  toOrderLines,
  toOrderRow,
  withoutCells,
} from "../../../app/utils/order";
import { emptyParticipantFilters } from "../../../app/utils/participantFilters";

const details = {
  orderNumber: "12345678",
  state: "Draft" as const,
  user: "alice",
  projectNumber: "",
  name: " ",
  applicationForm: null,
  filters: emptyParticipantFilters(),
  hiddenAssessmentIds: [],
  creationDate: "2026-12-30",
  today: "2026-12-31",
  isUpdate: false,
};

describe("toOrderRow", () => {
  it("leaves out what is not filled in", () => {
    expect(toOrderRow(details)).toMatchObject({
      projectNumber: null,
      name: null,
      email: null,
      updateDate: null,
      submissionDate: null,
      yearOfBirthFrom: null,
      yearOfBirthTo: null,
    });
  });

  it("stores the dates, email and filters of a submitted draft", () => {
    const filters = {
      ...emptyParticipantFilters(),
      gender: ["Female"],
      yearOfBirth: [1950, 2050] as [number, number],
    };
    const row = toOrderRow({
      ...details,
      state: "Submitted",
      user: "alice@example.org",
      filters,
      hiddenAssessmentIds: [2],
      isUpdate: true,
    });
    expect(row).toMatchObject({
      email: "alice@example.org",
      creationDate: "2026-12-30",
      updateDate: "2026-12-31",
      submissionDate: "2026-12-31",
      gender: ["Female"],
      yearOfBirthFrom: 1950,
      yearOfBirthTo: null,
      hiddenAssessments: [2],
    });
  });
});

describe("order lines", () => {
  it("has a line per selected cell", () => {
    expect(toOrderLines("1", toCells({ 7: [1, 2] }))).toEqual([
      { order: { orderNumber: "1" }, variableId: 7, assessmentId: 1 },
      { order: { orderNumber: "1" }, variableId: 7, assessmentId: 2 },
    ]);
  });

  it("finds the cells that were added or removed", () => {
    const before = toCells({ 7: [1, 2] });
    const after = toCells({ 7: [2], 8: [1] });
    expect(withoutCells(after, before)).toEqual(toCells({ 8: [1] }));
    expect(withoutCells(before, after)).toEqual(toCells({ 7: [1] }));
  });
});
