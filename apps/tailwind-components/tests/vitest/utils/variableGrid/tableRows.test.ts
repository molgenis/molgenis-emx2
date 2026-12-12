import { describe, expect, it } from "vitest";
import type { IGridVariable, ITopic } from "../../../../types/variableGrid";
import { otherGroupName } from "../../../../app/utils/variableGrid/otherGroups";
import {
  OTHER_TOPIC,
  setCollapseKey,
  tableRows,
} from "../../../../app/utils/variableGrid/tableRows";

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
const topics: ITopic[] = [
  { name: "Health" },
  { name: "Heart", parent: { name: "Health" } },
  { name: "Lifestyle" },
];
const describeRows = (rows: ReturnType<typeof tableRows>) =>
  rows.map((r) =>
    r.kind === "variable"
      ? `${r.variable.name}@${r.topic ?? "-"}`
      : r.kind === "header"
      ? `header:${r.topic}@${r.depth}`
      : `${r.kind}:${r.kind === "topic" ? r.topic : r.set}@${r.depth}`
  );
const none = new Set<string>();

describe("tableRows", () => {
  it("lists topics in tree order with own variables before child topics", () => {
    const rows = tableRows(
      [v("smoke", ["Lifestyle"]), v("bp", ["Heart"]), v("age", ["Health"])],
      topics,
      none,
      none
    );
    expect(describeRows(rows)).toEqual([
      "topic:Health@0",
      "age@Health",
      "topic:Heart@1",
      "bp@Heart",
      "topic:Lifestyle@0",
      "smoke@Lifestyle",
    ]);
  });

  it("shows a variable under both its topics and drops topics without rows", () => {
    const rows = tableRows(
      [v("both", ["Heart", "Lifestyle"])],
      topics,
      none,
      none
    );
    expect(describeRows(rows)).toEqual([
      "topic:Health@0",
      "topic:Heart@1",
      "both@Heart",
      "topic:Lifestyle@0",
      "both@Lifestyle",
    ]);
  });

  it("puts a variable without a known topic last, without heading", () => {
    const rows = tableRows(
      [v("loose", ["Unknown"]), v("smoke", ["Lifestyle"])],
      topics,
      none,
      none
    );
    expect(describeRows(rows)).toEqual([
      "topic:Lifestyle@0",
      "smoke@Lifestyle",
      "loose@-",
    ]);
  });

  it("puts a variable set among the variables of its topic as one parent row", () => {
    const vars = [
      v("a", ["Lifestyle"], "S"),
      v("b", ["Lifestyle"]),
      v("c", ["Lifestyle"], "S"),
    ];
    const collapsed = new Set([setCollapseKey("Lifestyle", "S")]);
    expect(describeRows(tableRows(vars, topics, none, collapsed))).toEqual([
      "topic:Lifestyle@0",
      "set:S@1",
      "b@Lifestyle",
    ]);
    expect(describeRows(tableRows(vars, topics, none, none))).toEqual([
      "topic:Lifestyle@0",
      "set:S@1",
      "a@Lifestyle",
      "c@Lifestyle",
      "b@Lifestyle",
    ]);
  });

  it("indents the members of an opened set one step deeper than the set row", () => {
    const rows = tableRows(
      [v("a", ["Lifestyle"], "S"), v("b", ["Lifestyle"])],
      topics,
      none,
      none
    );
    expect(
      rows.map((r) =>
        r.kind === "variable" ? [r.variable.name, r.depth] : [r.kind, r.depth]
      )
    ).toEqual([
      ["topic", 0],
      ["set", 1],
      ["a", 2],
      ["b", 1],
    ]);
  });

  it("collapsing a topic hides its rows and child topics but keeps its heading", () => {
    const rows = tableRows(
      [v("bp", ["Heart"]), v("age", ["Health"])],
      topics,
      new Set(["Health"]),
      none
    );
    expect(describeRows(rows)).toEqual(["topic:Health@0"]);
  });

  it.each([
    [
      "a header row sits right above the variables, not under a topic with only subtopics",
      none,
      true,
      ["topic:Health@0", "topic:Heart@1", "header:Heart@1", "a@Heart"],
    ],
    [
      "no header rows when the option is off",
      none,
      false,
      ["topic:Health@0", "topic:Heart@1", "a@Heart"],
    ],
    [
      "a collapsed topic has no header row",
      new Set(["Heart"]),
      true,
      ["topic:Health@0", "topic:Heart@1"],
    ],
  ])("%s", (_case, collapsed, headers, expected) => {
    const rows = tableRows(
      [v("a", ["Heart"])],
      topics,
      collapsed,
      none,
      headers
    );
    expect(describeRows(rows)).toEqual(expected);
  });

  it.each([
    [
      "a set row counts as a variable row: one topic header above it",
      [v("a", ["Heart"], "S")],
      none,
      ["topic:Heart@1", "header:Heart@1", "set:S@2", "a@Heart"],
    ],
    [
      "plain variables and a set share one header",
      [v("x", ["Heart"]), v("a", ["Heart"], "S")],
      none,
      ["topic:Heart@1", "header:Heart@1", "x@Heart", "set:S@2", "a@Heart"],
    ],
    [
      "a plain variable after set members needs no new header",
      [v("a", ["Heart"], "S"), v("x", ["Heart"])],
      none,
      ["topic:Heart@1", "header:Heart@1", "set:S@2", "a@Heart", "x@Heart"],
    ],
    [
      "a collapsed set keeps the header above it",
      [v("a", ["Heart"], "S")],
      new Set([setCollapseKey("Heart", "S")]),
      ["topic:Heart@1", "header:Heart@1", "set:S@2"],
    ],
  ])("%s", (_case, rows, collapsedSets, expected) => {
    const out = tableRows(rows, topics, none, collapsedSets, true);
    expect(describeRows(out).slice(1)).toEqual(expected);
  });

  it.each([
    [
      "sets start collapsed when open sets are given, loose variables stay",
      new Set<string>(),
      ["topic:Heart@1", "header:Heart@1", "x@Heart", "set:S@2", "set:T@2"],
    ],
    [
      "an opened set shows its members right under it",
      new Set([setCollapseKey("Heart", "S")]),
      [
        "topic:Heart@1",
        "header:Heart@1",
        "x@Heart",
        "set:S@2",
        "a@Heart",
        "set:T@2",
      ],
    ],
  ])("%s", (_case, openSets, expected) => {
    const rows = tableRows(
      [v("x", ["Heart"]), v("a", ["Heart"], "S"), v("b", ["Heart"], "T")],
      topics,
      none,
      none,
      true,
      openSets
    );
    expect(describeRows(rows).slice(1)).toEqual(expected);
  });

  it.each([
    [
      "variables without a topic form an Other group at the end when the Other topic exists",
      [...topics, { name: OTHER_TOPIC }],
      [
        "topic:Lifestyle@0",
        "header:Lifestyle@0",
        "b@Lifestyle",
        "topic:Other variables@0",
        "header:Other variables@0",
        "x@Other variables",
      ],
    ],
    [
      "without the Other topic they stay loose at the end",
      topics,
      ["topic:Lifestyle@0", "header:Lifestyle@0", "b@Lifestyle", "x@-"],
    ],
  ])("%s", (_case, tree, expected) => {
    const rows = tableRows(
      [v("b", ["Lifestyle"]), v("x", [])],
      tree,
      none,
      none,
      true
    );
    expect(describeRows(rows)).toEqual(expected);
  });
});

describe("tableRows with an Other group under a topic", () => {
  const O = otherGroupName("Health");
  const withOther: ITopic[] = [
    ...topics,
    { name: O, parent: { name: "Health" } },
  ];
  it.each([
    [
      "loose variables go after the subtopics, collapsed with the group",
      [v("age", ["Health"]), v("bp", ["Heart"])],
      new Set(["Heart", O]),
      ["topic:Health@0", "topic:Heart@1", `topic:${O}@1`],
    ],
    [
      "an opened group shows an event header and the loose variables",
      [v("age", ["Health"]), v("bp", ["Heart"])],
      new Set(["Heart"]),
      [
        "topic:Health@0",
        "topic:Heart@1",
        `topic:${O}@1`,
        `header:${O}@1`,
        `age@${O}`,
      ],
    ],
    [
      "every own variable of the topic, in a set or not, moves to the group",
      [v("age", ["Health"]), v("w", ["Health"], "S"), v("bp", ["Heart"])],
      new Set(["Heart", O]),
      ["topic:Health@0", "topic:Heart@1", `topic:${O}@1`],
    ],
    [
      "an opened group lists the sets among the variables",
      [v("age", ["Health"]), v("w", ["Health"], "S")],
      new Set(["Heart"]),
      [
        "topic:Health@0",
        `topic:${O}@1`,
        `header:${O}@1`,
        `age@${O}`,
        "set:S@2",
      ],
    ],
  ])("%s", (_case, variables, collapsedTopics, expected) => {
    const rows = tableRows(
      variables,
      withOther,
      collapsedTopics,
      none,
      true,
      new Set()
    );
    expect(describeRows(rows)).toEqual(expected);
  });
});
