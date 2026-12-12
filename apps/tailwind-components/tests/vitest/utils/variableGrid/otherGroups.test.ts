import { describe, expect, it } from "vitest";
import type { IGridVariable, ITopic } from "../../../../types/variableGrid";
import {
  otherGroupName,
  otherGroups,
  topicLabel,
} from "../../../../app/utils/variableGrid/otherGroups";

const v = (
  name: string,
  topics: string[],
  variableSet?: string
): IGridVariable => ({
  table: { name: "T" },
  name,
  keywords: topics.map((t) => ({ name: t })),
  ...(variableSet ? { variableSet: { name: variableSet } } : {}),
});
const tree: ITopic[] = [
  { name: "Health" },
  { name: "Heart", parent: { name: "Health" } },
  { name: "Lung", parent: { name: "Health" } },
];

describe("otherGroups", () => {
  it.each([
    [
      "own loose variables next to a subtopic",
      [v("a", ["Health"]), v("b", ["Heart"])],
      ["Health"],
    ],
    [
      "own variables in a set next to a subtopic",
      [v("a", ["Health"], "S"), v("b", ["Heart"])],
      ["Health"],
    ],
    [
      "own variables and a set but no subtopic",
      [v("a", ["Heart"]), v("b", ["Heart"], "S")],
      [],
    ],
    ["own loose variables only", [v("a", ["Heart"])], []],
    ["no variables", [], []],
  ])("%s", (_case, variables, parents) => {
    expect(otherGroups(tree, variables)).toEqual(
      parents.map((p) => ({ name: otherGroupName(p), parent: { name: p } }))
    );
  });

  it("shows the plain label for an Other group and the name for any other topic", () => {
    expect(topicLabel(otherGroupName("Heart"))).toBe("Other variables");
    expect(topicLabel("Heart")).toBe("Heart");
  });
});
