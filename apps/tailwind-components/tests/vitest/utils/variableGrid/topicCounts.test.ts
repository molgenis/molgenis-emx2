import { describe, it, expect } from "vitest";
import { topicCounts } from "../../../../app/utils/variableGrid/topicCounts";
import type { IGridVariable, ITopic } from "../../../../types/variableGrid";

const topics: ITopic[] = [
  { name: "A" },
  { name: "A1", parent: { name: "A" } },
  { name: "A2", parent: { name: "A" } },
  { name: "B" },
];
const variable = (name: string, ...keywords: string[]): IGridVariable => ({
  table: { name: "d" },
  name,
  keywords: keywords.map((k) => ({ name: k })),
});

describe("topicCounts", () => {
  it.each([
    ["no variables", [], {}],
    [
      "a variable counts for its topic and every ancestor",
      [variable("v1", "A1")],
      { A: 1, A1: 1 },
    ],
    [
      "a variable in two subtopics counts once for the parent",
      [variable("v1", "A1", "A2")],
      { A: 1, A1: 1, A2: 1 },
    ],
    [
      "variables add up per topic",
      [variable("v1", "A1"), variable("v2", "A2"), variable("v3", "B")],
      { A: 2, A1: 1, A2: 1, B: 1 },
    ],
    [
      "a variable without a topic counts for the Other group when it exists",
      [variable("v1", "Unknown")],
      { "Other variables": 1 },
      [...topics, { name: "Other variables" }],
    ],
    [
      "a variable without a known topic counts nowhere",
      [variable("v1", "Unknown"), variable("v2")],
      {},
    ],
  ] as [string, IGridVariable[], Record<string, number>, ITopic[]?][])(
    "%s",
    (_case, rows, expected, tree) => {
      expect(Object.fromEntries(topicCounts(rows, tree ?? topics))).toEqual(
        expected
      );
    }
  );
});

describe("topicCounts with an Other group", () => {
  it("counts the loose own variables in the group and in the topic", () => {
    const group = "Health › Other variables";
    const tree = [
      { name: "Health" },
      { name: "Heart", parent: { name: "Health" } },
      { name: group, parent: { name: "Health" } },
    ];
    const rows = [
      { table: { name: "T" }, name: "a", keywords: [{ name: "Health" }] },
      { table: { name: "T" }, name: "b", keywords: [{ name: "Heart" }] },
    ];
    expect(topicCounts(rows, tree)).toEqual(
      new Map([
        ["Health", 2],
        ["Heart", 1],
        [group, 1],
      ])
    );
  });
});
