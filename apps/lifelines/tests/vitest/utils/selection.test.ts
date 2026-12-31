import { describe, expect, it } from "vitest";
import {
  areAllSelected,
  groupSelection,
  toggleCells,
} from "../../../app/utils/selection";

const cell = (variableId: number, assessmentId: number) => ({
  variableId,
  assessmentId,
});

describe("toggleCells", () => {
  it("selects a cell, and deselects it again", () => {
    const selected = toggleCells({}, [cell(1, 2)]);
    expect(selected).toEqual({ 1: [2] });
    expect(toggleCells(selected, [cell(1, 2)])).toEqual({});
  });

  it("completes a partly selected group before it deselects", () => {
    const cells = [cell(1, 1), cell(1, 2), cell(2, 1)];
    const selected = toggleCells({ 1: [1] }, cells);
    expect(selected).toEqual({ 1: [1, 2], 2: [1] });
    expect(areAllSelected(selected, cells)).toBe(true);
    expect(toggleCells(selected, cells)).toEqual({});
  });

  it("keeps cells outside the group", () => {
    expect(toggleCells({ 1: [1, 9], 5: [1] }, [cell(1, 1)])).toEqual({
      1: [9],
      5: [1],
    });
  });

  it("does not see an empty group as selected", () => {
    expect(areAllSelected({ 1: [1] }, [])).toBe(false);
  });
});

describe("groupSelection", () => {
  const assessments = [
    { id: 1, name: "1a" },
    { id: 2, name: "2a" },
  ];
  const sleep = {
    name: "Sleep",
    sections: [{ name: "Wellbeing" }, { name: "Lifestyle" }],
  };

  it("lists a variable in each of its sections, with its assessments in order", () => {
    const variables = [
      { id: 7, name: "SLEEP_1", label: "Hours of sleep", subsections: [sleep] },
      { id: 8, name: "SLEEP_2", subsections: [sleep] },
      { id: 9, name: "NOT_SELECTED", subsections: [sleep] },
    ];
    const subsections = [
      {
        name: "Sleep",
        variables: [
          { id: 7, label: "Hours of sleep", assessments: ["1a", "2a"] },
          { id: 8, label: "SLEEP_2", assessments: ["2a"] },
        ],
      },
    ];
    expect(
      groupSelection({ 7: [2, 1], 8: [2] }, variables, assessments)
    ).toEqual([
      { name: "Lifestyle", subsections },
      { name: "Wellbeing", subsections },
    ]);
  });

  it("still lists a variable without a subsection", () => {
    const groups = groupSelection(
      { 7: [1] },
      [{ id: 7, name: "X" }],
      assessments
    );
    expect(groups[0]?.name).toBe("Other");
    expect(groups[0]?.subsections[0]?.variables[0]?.label).toBe("X");
  });
});
