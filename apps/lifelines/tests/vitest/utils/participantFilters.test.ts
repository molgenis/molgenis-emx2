import { describe, expect, it } from "vitest";
import {
  emptyParticipantFilters,
  toWhoConditions,
} from "../../../app/utils/participantFilters";

describe("toWhoConditions", () => {
  it("has no conditions without filters", () => {
    expect(toWhoConditions(emptyParticipantFilters())).toEqual([]);
  });

  it("has one condition for each filter in use", () => {
    const conditions = toWhoConditions({
      ageAtBaseline: ["0-17", "18-64"],
      ageAtSecondAssessment: ["18-64"],
      ageAtThirdAssessment: ["65+"],
      yearOfBirth: [1950, 2050],
      gender: ["Female"],
      subcohorts: ["subcohortgwas_group", "subcohortdeep_group"],
    });

    expect(conditions).toEqual([
      { age_group_at_1a: { name: { equals: ["0-17", "18-64"] } } },
      { age_group_at_2a: { name: { equals: ["18-64"] } } },
      { age_group_at_3a: { name: { equals: ["65+"] } } },
      { year_of_birth: { between: [1950, 2050] } },
      { gender_group: { name: { equals: ["Female"] } } },
      {
        _or: [
          { subcohortgwas_group: { equals: true } },
          { subcohortdeep_group: { equals: true } },
        ],
      },
    ]);
  });
});
