import { describe, expect, it } from "vitest";
import {
  toCountsQuery,
  toVariableRows,
} from "../../../app/utils/participantCounts";

const first = { id: 1 };
const second = { id: 2 };
const variables = [
  {
    id: 10,
    name: "SMOKING",
    label: "Smoking",
    variants: [
      { id: 102, assessment_id: first },
      { id: 101, assessment_id: first },
      { id: 201, assessment_id: second },
    ],
  },
  {
    id: 11,
    name: "STRESS",
    variants: [
      { id: 101, assessment_id: first },
      { id: 102, assessment_id: first },
    ],
  },
  { id: 12, name: "SLEEP" },
];

describe("toCountsQuery", () => {
  it("counts the variants of an assessment together, and each combination once", () => {
    const query = toCountsQuery(variables)!;

    expect(query.match(/Who_agg/g)).toHaveLength(2);
    expect(query).toContain("variants_101_102: Who_agg");
    expect(query).toContain("variants_201: Who_agg");
  });

  it("returns undefined when there is nothing to count", () => {
    expect(toCountsQuery([{ id: 12, name: "SLEEP" }])).toBeUndefined();
  });
});

describe("toVariableRows", () => {
  it("has a count for each assessment with the variable, also when it is 0", () => {
    const rows = toVariableRows(variables, {
      variants_101_102: { count: 30 },
      variants_201: { count: 0 },
    });

    expect(rows.map((row) => row.counts)).toEqual([
      { 1: 30, 2: 0 },
      { 1: 30 },
      {},
    ]);
  });
});
