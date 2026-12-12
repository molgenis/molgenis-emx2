import { describe, it, expect } from "vitest";
import { cellKey } from "../../../../app/utils/variableGrid/cellKey";
import { groupCart } from "../../../../app/utils/variableGrid/groupCart";
import type { IGridVariable, ITopic } from "../../../../types/variableGrid";

const ref = (name: string, table = "T") => ({ table, name });

const topics: ITopic[] = [
  { name: "Lifestyle" },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Anthropometry" },
];
const variables: IGridVariable[] = [
  { table: { name: "T" }, name: "fruit", keywords: [{ name: "Diet" }] },
  {
    table: { name: "T" },
    name: "bmi",
    keywords: [{ name: "Anthropometry" }, { name: "Diet" }],
  },
  { table: { name: "T" }, name: "plain" },
  {
    table: { name: "T" },
    name: "odd",
    keywords: [{ name: "Not a listed topic" }],
  },
];
const events = ["e1", "e2", "e3"];
const sel = (...pairs: [string, string][]) =>
  new Set(
    pairs.map(([variable, collectionEvent]) =>
      cellKey({ variable: ref(variable), collectionEvent })
    )
  );
const cart = (selection: ReadonlySet<string>) =>
  groupCart(selection, variables, topics, events);

describe("groupCart", () => {
  it("is empty for an empty selection", () => {
    expect(cart(new Set())).toEqual([]);
  });

  it("groups by topic, then variable, then collection event in list order", () => {
    expect(cart(sel(["fruit", "e2"], ["fruit", "e1"]))).toEqual([
      {
        topic: "Diet",
        variables: [{ variable: ref("fruit"), collectionEvents: ["e1", "e2"] }],
      },
    ]);
  });

  it("lists the child variables of a variable set, not the set", () => {
    const inSet: IGridVariable[] = ["a", "b"].map((name) => ({
      table: { name: "T" },
      name,
      keywords: [{ name: "Anthropometry" }],
      variableSet: { name: "Body" },
    }));
    const groups = groupCart(
      sel(["a", "e1"], ["b", "e2"]),
      inSet,
      topics,
      events
    );
    expect(
      groups.map((g) => [g.topic, g.variables.map((v) => v.variable.name)])
    ).toEqual([["Anthropometry", ["a", "b"]]]);
  });

  it("lists a variable under two topics once, under its first topic", () => {
    expect(cart(sel(["bmi", "e1"]))).toEqual([
      {
        topic: "Anthropometry",
        variables: [{ variable: ref("bmi"), collectionEvents: ["e1"] }],
      },
    ]);
  });

  it("keeps variables in table order inside a topic", () => {
    const inDiet: IGridVariable[] = ["pear", "apple"].map((name) => ({
      table: { name: "T" },
      name,
      keywords: [{ name: "Diet" }],
    }));
    const groups = groupCart(
      sel(["apple", "e1"], ["pear", "e1"]),
      inDiet,
      topics,
      events
    );
    expect(groups[0]!.variables.map((v) => v.variable.name)).toEqual([
      "pear",
      "apple",
    ]);
  });

  it.each([
    ["has no topic", "plain"],
    ["has only a topic that is not listed", "odd"],
    ["is not in the variable list", "gone"],
  ])("puts a variable that %s in a last group without a topic", (_c, name) => {
    const groups = cart(sel([name, "e1"], ["fruit", "e1"]));
    expect(groups.map((g) => g.topic)).toEqual(["Diet", undefined]);
    expect(groups[1]!.variables).toEqual([
      { variable: ref(name), collectionEvents: ["e1"] },
    ]);
  });

  it("keeps an event that is not in the event list", () => {
    expect(cart(sel(["fruit", "x"], ["fruit", "e1"]))[0]!.variables).toEqual([
      { variable: ref("fruit"), collectionEvents: ["e1", "x"] },
    ]);
  });

  it("keeps variables with the same name in different tables apart", () => {
    const twins: IGridVariable[] = [
      { table: { name: "T1" }, name: "x", keywords: [{ name: "Diet" }] },
      { table: { name: "T2" }, name: "x", keywords: [{ name: "Diet" }] },
    ];
    const selection = new Set([
      cellKey({ variable: ref("x", "T1"), collectionEvent: "e1" }),
      cellKey({ variable: ref("x", "T2"), collectionEvent: "e2" }),
      cellKey({ variable: ref("x", "T9"), collectionEvent: "e3" }),
    ]);
    expect(groupCart(selection, twins, topics, events)).toEqual([
      {
        topic: "Diet",
        variables: [
          { variable: ref("x", "T1"), collectionEvents: ["e1"] },
          { variable: ref("x", "T2"), collectionEvents: ["e2"] },
        ],
      },
      {
        topic: undefined,
        variables: [{ variable: ref("x", "T9"), collectionEvents: ["e3"] }],
      },
    ]);
  });
});
