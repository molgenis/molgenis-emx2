import { describe, it, expect } from "vitest";
import {
  toggleTopic,
  topicCheckState,
} from "../../../../app/utils/variableGrid/topicSelection";
import type { CheckState, ITopic } from "../../../../types/variableGrid";

const topics: ITopic[] = [
  { name: "Lifestyle" },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Fruit", parent: { name: "Diet" } },
  { name: "Smoking", parent: { name: "Lifestyle" } },
  { name: "Anthropometry" },
];

describe("topicCheckState", () => {
  it.each<[string, string[], string, CheckState]>([
    ["nothing selected", [], "Diet", "unchecked"],
    ["the topic itself", ["Diet"], "Diet", "checked"],
    ["an ancestor covers it", ["Lifestyle"], "Fruit", "checked"],
    ["a descendant only", ["Fruit"], "Lifestyle", "indeterminate"],
    ["a sibling only", ["Smoking"], "Diet", "unchecked"],
    ["an unrelated root", ["Anthropometry"], "Lifestyle", "unchecked"],
  ])("%s", (_name, selected, topic, expected) => {
    expect(topicCheckState(selected, topic, topics)).toBe(expected);
  });
});

describe("toggleTopic", () => {
  it("adds an unchecked topic", () => {
    expect(toggleTopic([], "Diet", topics)).toEqual(["Diet"]);
  });

  it("removes a topic that is selected itself", () => {
    expect(toggleTopic(["Diet", "Smoking"], "Diet", topics)).toEqual([
      "Smoking",
    ]);
  });

  it("replaces selected descendants by the topic", () => {
    expect(
      toggleTopic(["Fruit", "Anthropometry"], "Lifestyle", topics)
    ).toEqual(["Anthropometry", "Lifestyle"]);
  });

  it("leaves the selection alone for a topic covered by an ancestor", () => {
    expect(toggleTopic(["Lifestyle"], "Fruit", topics)).toEqual(["Lifestyle"]);
  });
});
