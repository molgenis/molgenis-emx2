import { describe, expect, it } from "vitest";
import type { IGridVariable, ITopic } from "../../../../types/variableGrid";
import {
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

  it("groups a variable set under one set row and collapses it alone", () => {
    const vars = [
      v("a", ["Lifestyle"], "S"),
      v("b", ["Lifestyle"]),
      v("c", ["Lifestyle"], "S"),
    ];
    expect(describeRows(tableRows(vars, topics, none, none))).toEqual([
      "topic:Lifestyle@0",
      "set:S@1",
      "a@Lifestyle",
      "c@Lifestyle",
      "b@Lifestyle",
    ]);
    const collapsed = new Set([setCollapseKey("Lifestyle", "S")]);
    expect(describeRows(tableRows(vars, topics, none, collapsed))).toEqual([
      "topic:Lifestyle@0",
      "set:S@1",
      "b@Lifestyle",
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
});
