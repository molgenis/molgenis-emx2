import { describe, it, expect } from "vitest";
import {
  childrenOf,
  chooseTopics,
  crumb,
  nextHeading,
  openedTopics,
  rootOf,
  siblingsOf,
  subtopicsOf,
  topicPath,
  topicSteps,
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

describe("subtopicsOf", () => {
  it.each([
    ["A", ["A1", "A2", "A2x"]],
    ["B", ["B1"]],
    ["C", []],
  ])("lists the subtopics of %s in tree order", (main, expected) => {
    expect(subtopicsOf(main, topics)).toEqual(expected);
  });
});

describe("openedTopics", () => {
  it.each([
    ["main A open", "A", false, ["A", "A1", "A2", "A2x"]],
    ["main B open", "B", false, ["B", "B1"]],
    ["no main open", undefined, false, []],
    ["searching opens every topic", "B", true, order],
    ["searching with none open opens every topic", undefined, true, order],
  ])("%s", (_case, main, searching, expected) => {
    expect([...openedTopics(topics, main, searching)].sort()).toEqual(
      [...expected].sort()
    );
  });
});

describe("crumb", () => {
  it.each([
    ["a main topic heading", "A", { main: "A" }],
    ["a subtopic", "A1", { main: "A", sub: "A1" }],
    ["a deeper subtopic", "A2x", { main: "A", sub: "A2x" }],
    ["no topic", undefined, {}],
  ])("%s", (_case, topic, expected) => {
    expect(crumb(topic, topics)).toEqual(expected);
  });
});

describe("topicSteps", () => {
  it.each([
    ["at the main topic", "A", { nextSub: "A1", nextMain: "B" }],
    ["at a first subtopic", "A1", { nextSub: "A2", nextMain: "B" }],
    ["at a deeper subtopic", "A2x", { nextMain: "B" }],
    ["in the second main topic", "B", { nextSub: "B1", nextMain: "C" }],
    ["at its last subtopic", "B1", { nextMain: "C" }],
    ["in the last main topic", "C", {}],
    ["with no current topic", undefined, { nextMain: "A" }],
  ])("%s", (_case, current, expected) => {
    expect(topicSteps(current, order, topics)).toEqual(expected);
  });

  it("only offers topics that are in the order, as when a search leaves some out", () => {
    expect(topicSteps("A1", ["A", "A1", "C"], topics)).toEqual({
      nextMain: "C",
    });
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

describe("siblingsOf and childrenOf", () => {
  it.each([
    ["a main topic lists the main topics", "A", order, ["A", "B", "C"]],
    [
      "a subtopic lists the subtopics of its main topic",
      "A2",
      order,
      ["A1", "A2"],
    ],
    ["a sub-subtopic lists its own level", "A2x", order, ["A2x"]],
    ["only topics in the order", "A1", ["A", "A2", "B"], ["A2"]],
  ])("%s", (_case, topic, among, expected) => {
    expect(siblingsOf(topic, topics, among)).toEqual(expected);
  });

  it.each([
    ["A", ["A1", "A2"]],
    ["A2", ["A2x"]],
    ["A1", []],
  ])("lists the children of %s", (topic, expected) => {
    expect(childrenOf(topic, topics, order)).toEqual(expected);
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
  ])("%s", (_case, stack, expected) => {
    expect(nextHeading(stack, order, topics)).toBe(expected);
  });

  it("skips topics that are not in the order", () => {
    expect(nextHeading(["A", "A1"], ["A", "A1", "B"], topics)).toBe("B");
  });
});

describe("chooseTopics", () => {
  it.each([
    ["a topic whose subtopics are all closed", "A", [], ["A1", "A2"]],
    ["a topic with a subtopic already open below", "A", ["A", "A1"], []],
    ["a topic without subtopics", "C", ["C"], []],
  ])("%s", (_case, last, open, expected) => {
    expect(chooseTopics(last, topics, order, new Set(open))).toEqual(expected);
  });
});
