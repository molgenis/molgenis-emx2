import { describe, it, expect } from "vitest";
import { topicsToTreeNodes } from "../../../../app/utils/variableGrid/topicNodes";
import type { ITopic } from "../../../../types/variableGrid";

describe("topicsToTreeNodes", () => {
  it("nests topics under their parent, keeping the given order", () => {
    const topics: ITopic[] = [
      { name: "Lifestyle" },
      { name: "Smoking", parent: { name: "Lifestyle" } },
      { name: "Diet", parent: { name: "Lifestyle" } },
      { name: "Fruit", parent: { name: "Diet" } },
      { name: "Body" },
    ];
    expect(topicsToTreeNodes(topics)).toEqual([
      {
        name: "Lifestyle",
        children: [
          { name: "Smoking", children: [] },
          { name: "Diet", children: [{ name: "Fruit", children: [] }] },
        ],
      },
      { name: "Body", children: [] },
    ]);
  });

  it("makes a topic a root when its parent is not in the list", () => {
    expect(
      topicsToTreeNodes([{ name: "Diet", parent: { name: "Missing" } }])
    ).toEqual([{ name: "Diet", children: [] }]);
  });

  it("carries the definition and the ontology term of a topic", () => {
    expect(
      topicsToTreeNodes([
        {
          name: "Diet",
          definition: "What people eat.",
          ontologyTermURI: "https://x/diet",
        },
      ])
    ).toEqual([
      {
        name: "Diet",
        description: "What people eat.",
        uri: "https://x/diet",
        children: [],
      },
    ]);
  });
});
