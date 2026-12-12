import { describe, it, expect } from "vitest";
import {
  collapseAll,
  expandAll,
  expandedTopics,
  FRESH_TOPICS,
  searchExpanded,
  searchCollapseAll,
  openTopicExclusive,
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
  ...opened: string[]
): ITopicOpen => ({
  main,
  opened: new Set(opened),
});
const sorted = (s: Set<string> | ReadonlySet<string>) => [...s].sort();
const all = new Set(order);

describe("expandedTopics", () => {
  it.each([
    ["nothing is open at the start", state(undefined), undefined, all, []],
    [
      "an opened main topic shows only itself",
      state("A"),
      undefined,
      all,
      ["A"],
    ],
    [
      "an opened subtopic adds itself",
      state("A", "A2"),
      undefined,
      all,
      ["A", "A2"],
    ],
    ["no main topic open", state(null, "A2"), undefined, all, []],
    [
      "a main topic without matches falls back to the default",
      state("B"),
      "A",
      new Set(["A", "A1"]),
      ["A"],
    ],
    [
      "opened topics of another main topic do not show",
      state("B", "A1"),
      undefined,
      all,
      ["B"],
    ],
  ])("%s", (_case, s, defaultMain, available, expected) => {
    expect(sorted(expandedTopics(s, defaultMain, topics, available))).toEqual(
      [...expected].sort()
    );
  });
});

describe("openTopicState (browse walks one level at a time)", () => {
  it.each([
    ["open a main topic", state(undefined), "A", "A", []],
    [
      "another main topic closes the first and forgets its subtopics",
      state("A", "A1"),
      "C",
      "C",
      [],
    ],
    [
      "a topic with exactly one subtopic opens it too",
      state(undefined),
      "B",
      "B",
      ["B1"],
    ],
    ["a lone subtopic chain opens down", state("A"), "A2", "A", ["A2", "A2x"]],
    ["open a subtopic of the open main topic", state("A"), "A1", "A", ["A1"]],
    [
      "opening a subtopic keeps the other opened ones",
      state("A", "A1"),
      "A2",
      "A",
      ["A1", "A2", "A2x"],
    ],
    [
      "a nested topic opens its ancestors, not their siblings",
      state("A"),
      "A2x",
      "A",
      ["A2", "A2x"],
    ],
    ["a closed main topic opens", state(null, "A1"), "A", "A", []],
  ])("%s", (_case, from, topic, main, opened) => {
    const next = openTopicState(from, topic, topics, order, undefined);
    expect(next.main).toBe(main);
    expect(sorted(next.opened)).toEqual(opened);
  });
});

describe("toggleTopicState", () => {
  it.each([
    ["an open main topic closes", state("A"), "A", true, null, []],
    [
      "a closed main topic opens and closes the other",
      state("A", "A1"),
      "B",
      false,
      "B",
      ["B1"],
    ],
    [
      "an open subtopic collapses",
      state("A", "A1", "A2"),
      "A1",
      true,
      "A",
      ["A2"],
    ],
    [
      "collapsing a subtopic also forgets what was opened below it",
      state("A", "A2", "A2x"),
      "A2",
      true,
      "A",
      [],
    ],
    [
      "a collapsed subtopic opens one level",
      state("A"),
      "A2",
      false,
      "A",
      ["A2", "A2x"],
    ],
  ])("%s", (_case, from, topic, expanded, main, opened) => {
    const next = toggleTopicState(
      from,
      topic,
      expanded,
      topics,
      order,
      undefined
    );
    expect(next.main).toBe(main);
    expect(sorted(next.opened)).toEqual(opened);
  });
});

describe("collapseAll and expandAll", () => {
  it("collapse all keeps the open main topic and folds every subtopic", () => {
    const next = collapseAll(state("B", "B1"));
    expect(next.main).toBe("B");
    expect(next.opened.size).toBe(0);
  });

  it("expand all opens every subtopic of the open main topic only", () => {
    const next = expandAll(state("A"), topics);
    expect(next.main).toBe("A");
    expect(sorted(next.opened)).toEqual(["A1", "A2", "A2x"]);
  });

  it("expand all without an open main topic changes nothing", () => {
    expect(expandAll(state(null), topics).opened.size).toBe(0);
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

describe("openTopicExclusive (the pinned heading and jumps)", () => {
  it.each([
    [
      "a sibling subtopic replaces the open one",
      state("A", "A1"),
      "A2",
      "A",
      ["A2", "A2x"],
    ],
    [
      "the open sibling's own subtopics close with it",
      state("A", "A2", "A2x"),
      "A1",
      "A",
      ["A1"],
    ],
    [
      "a main topic replaces the open main topic",
      state("A", "A1"),
      "C",
      "C",
      [],
    ],
    ["an ancestor stays open", state("A", "A2"), "A2x", "A", ["A2", "A2x"]],
  ])("%s", (_case, from, topic, main, opened) => {
    const next = openTopicExclusive(from, topic, topics, order, undefined);
    expect(next.main).toBe(main);
    expect(sorted(next.opened)).toEqual(opened);
  });
});

describe("openTopicState with an Other group as the only child topic", () => {
  const group = "Health › Other variables";
  const tree = [
    { name: "Health" },
    { name: group, parent: { name: "Health" } },
  ];
  it.each([
    ["the topic has no sets", new Set<string>(), new Set([group])],
    [
      "the topic also holds sets, which are a second sub-item",
      new Set(["Health"]),
      new Set<string>(),
    ],
  ])("when %s", (_case, holdsSets, opened) => {
    const next = openTopicState(
      FRESH_TOPICS,
      "Health",
      tree,
      ["Health", group],
      undefined,
      holdsSets
    );
    expect(next.opened).toEqual(opened);
  });
});
