import { describe, it, expect } from "vitest";
import {
  nextHeading,
  rootOf,
  topicPath,
} from "../../../../app/utils/variableGrid/topicNavigation";
import type { ITopic } from "../../../../types/variableGrid";

const topics: ITopic[] = [
  { name: "A" },
  { name: "A1", parent: { name: "A" } },
  { name: "A2", parent: { name: "A" } },
  { name: "A2x", parent: { name: "A2" } },
  { name: "B" },
  { name: "B1", parent: { name: "B" } },
  { name: "C" },
];
const order = ["A", "A1", "A2", "A2x", "B", "B1", "C"];

describe("rootOf", () => {
  it.each([
    ["A", "A"],
    ["A1", "A"],
    ["A2x", "A"],
    ["B1", "B"],
    ["C", "C"],
    ["unknown", "unknown"],
  ])("%s belongs to main topic %s", (topic, expected) => {
    expect(rootOf(topic, topics)).toBe(expected);
  });
});

describe("topicPath", () => {
  it.each([
    ["A", ["A"]],
    ["A1", ["A", "A1"]],
    ["A2x", ["A", "A2", "A2x"]],
    ["unknown", ["unknown"]],
  ])("%s has path %j", (topic, expected) => {
    expect(topicPath(topic, topics)).toEqual(expected);
  });
});

describe("nextHeading", () => {
  it.each([
    ["a main topic goes to the next main topic", ["A"], "B"],
    ["a subtopic goes to its next sibling", ["A", "A1"], "A2"],
    ["the last subtopic goes to the next main topic", ["A", "A2"], "B"],
    ["a sub-subtopic with no sibling goes up a level", ["A", "A2", "A2x"], "B"],
    ["the last main topic has none", ["C"], undefined],
    ["the last subtopic of the last main topic has none", ["C"], undefined],
    ["no stack points at the first main topic", [], "A"],
    ["the next sibling at the deepest level", ["B", "B1"], "C"],
    ["the last subtopic one level up", ["A", "A2"], "B"],
  ])("%s", (_case, stack, expected) => {
    expect(nextHeading(stack, order, topics)).toBe(expected);
  });

  it("skips topics that are not in the order", () => {
    expect(nextHeading(["A", "A1"], ["A", "A1", "B"], topics)).toBe("B");
  });
});
