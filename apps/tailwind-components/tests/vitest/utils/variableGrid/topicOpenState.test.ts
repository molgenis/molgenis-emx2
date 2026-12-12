import { describe, it, expect } from "vitest";
import {
  collapseAll,
  expandAll,
  expandedTopics,
  searchExpanded,
  searchCollapseAll,
  openTopicState,
  toggleTopicState,
  type ITopicOpen,
} from "../../../../app/utils/variableGrid/topicOpenState";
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
const state = (
  main: string | null | undefined,
  ...collapsed: string[]
): ITopicOpen => ({
  main,
  collapsed: new Set(collapsed),
});
const sorted = (s: Set<string> | ReadonlySet<string>) => [...s].sort();

const all = new Set(order);
describe("expandedTopics", () => {
  it.each([
    [
      "the default main topic with everything open",
      state(undefined),
      "A",
      all,
      ["A", "A1", "A2", "A2x"],
    ],
    ["a chosen main topic", state("B"), "A", all, ["B", "B1"]],
    ["a collapsed subtopic", state("A", "A2"), "A", all, ["A", "A1", "A2x"]],
    ["no main topic open", state(null), "A", all, []],
    [
      "a chosen main topic without matches falls back to the first match",
      state("B", "B1"),
      "A",
      new Set(["A", "A1"]),
      ["A", "A1", "A2", "A2x"],
    ],
    [
      "a search keeps the collapse of a main topic with matches",
      state("A", "A2"),
      "A",
      new Set(["A", "A1", "A2", "A2x"]),
      ["A", "A1", "A2x"],
    ],
  ])("%s", (_case, s, defaultMain, available, expected) => {
    expect(sorted(expandedTopics(s, defaultMain, topics, available))).toEqual(
      [...expected].sort()
    );
  });
});

describe("openTopicState", () => {
  it.each([
    ["another main topic resets collapse", state("A", "A1"), "B", state("B")],
    [
      "a collapsed subtopic opens",
      state("A", "A1", "A2"),
      "A1",
      state("A", "A2"),
    ],
    [
      "a nested topic opens its ancestors",
      state("A", "A2", "A2x"),
      "A2x",
      state("A"),
    ],
    [
      "a topic opens its first sub-item too",
      state("A", "A2", "A2x"),
      "A2",
      state("A"),
    ],
    ["a closed main topic opens", state(null), "A", state("A")],
    [
      "from the default main to another",
      state(undefined, "A1"),
      "B",
      state("B"),
    ],
    [
      "a topic in the default main keeps the rest collapsed",
      state(undefined, "A1", "A2"),
      "A2",
      state(undefined, "A1"),
    ],
  ])("%s", (_case, from, topic, expected) => {
    const next = openTopicState(from, topic, topics, order, "A");
    expect(next.main).toBe(expected.main === undefined ? "A" : expected.main);
    expect(sorted(next.collapsed)).toEqual(sorted(expected.collapsed));
  });
});

describe("toggleTopicState", () => {
  it.each([
    ["an open main topic closes", state("A"), "A", true, null, []],
    [
      "a closed main topic opens and closes the other",
      state("A"),
      "B",
      false,
      "B",
      [],
    ],
    ["an expanded subtopic collapses", state("A"), "A1", true, "A", ["A1"]],
    ["a collapsed subtopic expands", state("A", "A1"), "A1", false, "A", []],
    [
      "collapsing keeps the other collapsed topics",
      state("A", "A2"),
      "A1",
      true,
      "A",
      ["A1", "A2"],
    ],
  ])("%s", (_case, from, topic, expanded, main, collapsed) => {
    const next = toggleTopicState(from, topic, expanded, topics, order, "A");
    expect(next.main).toBe(main);
    expect(sorted(next.collapsed)).toEqual(collapsed);
  });
});

describe("collapseAll and expandAll", () => {
  it("collapses every subtopic and keeps the open main topic", () => {
    const next = collapseAll(state("B"), topics);
    expect(next.main).toBe("B");
    expect(sorted(next.collapsed)).toEqual(["A1", "A2", "A2x", "B1"]);
  });

  it("expands every subtopic and keeps the open main topic", () => {
    const next = expandAll(state("A", "A1", "A2"));
    expect(next.main).toBe("A");
    expect(next.collapsed.size).toBe(0);
  });
});

describe("search state", () => {
  const matches = new Set(["A", "A1", "A2", "B", "B1"]);
  it.each([
    ["every topic with a match is open", [], ["A", "A1", "A2", "B", "B1"]],
    ["the user can collapse one", ["A2"], ["A", "A1", "B", "B1"]],
    [
      "a collapse of a topic without matches changes nothing",
      ["C"],
      ["A", "A1", "A2", "B", "B1"],
    ],
  ])("%s", (_case, collapsed, expected) => {
    expect(sorted(searchExpanded(matches, new Set(collapsed)))).toEqual(
      expected
    );
  });

  it("collapse all keeps the main topics open and folds every subtopic", () => {
    expect(sorted(searchCollapseAll(matches, topics))).toEqual([
      "A1",
      "A2",
      "B1",
    ]);
  });
});
