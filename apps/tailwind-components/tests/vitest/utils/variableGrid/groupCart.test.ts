import { describe, it, expect } from "vitest";
import { cellKey } from "../../../../app/utils/variableGrid/cellKey";
import { groupCart } from "../../../../app/utils/variableGrid/groupCart";
import type { IGridVariable, ITopic } from "../../../../types/variableGrid";

const topics: ITopic[] = [
  { name: "Lifestyle" },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Anthropometry" },
];
const variables: IGridVariable[] = [
  { name: "fruit", keywords: [{ name: "Diet" }] },
  { name: "bmi", keywords: [{ name: "Anthropometry" }, { name: "Diet" }] },
  { name: "plain" },
];
const sel = (...pairs: [string, string][]) =>
  new Set(
    pairs.map(([variable, collectionEvent]) =>
      cellKey({ variable, collectionEvent })
    )
  );

describe("groupCart", () => {
  it("is empty for an empty selection", () => {
    expect(groupCart(new Set(), variables, topics)).toEqual([]);
  });

  it("groups by topic, then variable, then collection event", () => {
    expect(
      groupCart(sel(["fruit", "e2"], ["fruit", "e1"]), variables, topics)
    ).toEqual([
      {
        topic: "Diet",
        variables: [{ variable: "fruit", collectionEvents: ["e2", "e1"] }],
      },
    ]);
  });

  it("shows a variable under two topics under both, in topic order", () => {
    expect(groupCart(sel(["bmi", "e1"]), variables, topics)).toEqual([
      {
        topic: "Diet",
        variables: [{ variable: "bmi", collectionEvents: ["e1"] }],
      },
      {
        topic: "Anthropometry",
        variables: [{ variable: "bmi", collectionEvents: ["e1"] }],
      },
    ]);
  });

  it("puts a variable without a topic in a last group without a topic", () => {
    expect(
      groupCart(sel(["plain", "e1"], ["fruit", "e1"]), variables, topics).map(
        (g) => g.topic
      )
    ).toEqual(["Diet", undefined]);
  });

  it("keeps variables in table order inside a topic", () => {
    const groups = groupCart(
      sel(["bmi", "e1"], ["fruit", "e1"]),
      variables,
      topics
    );
    expect(groups[0]!.variables.map((v) => v.variable)).toEqual([
      "fruit",
      "bmi",
    ]);
  });
});
