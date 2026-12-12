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
  { name: "odd", keywords: [{ name: "Not a listed topic" }] },
];
const events = ["e1", "e2", "e3"];
const sel = (...pairs: [string, string][]) =>
  new Set(
    pairs.map(([variable, collectionEvent]) =>
      cellKey({ variable, collectionEvent })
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
        variables: [{ variable: "fruit", collectionEvents: ["e1", "e2"] }],
      },
    ]);
  });

  it("shows a variable under two topics under both, in topic order", () => {
    expect(cart(sel(["bmi", "e1"]))).toEqual([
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

  it("keeps variables in table order inside a topic", () => {
    const groups = cart(sel(["bmi", "e1"], ["fruit", "e1"]));
    expect(groups[0]!.variables.map((v) => v.variable)).toEqual([
      "fruit",
      "bmi",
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
      { variable: name, collectionEvents: ["e1"] },
    ]);
  });

  it("keeps an event that is not in the event list", () => {
    expect(cart(sel(["fruit", "x"], ["fruit", "e1"]))[0]!.variables).toEqual([
      { variable: "fruit", collectionEvents: ["e1", "x"] },
    ]);
  });
});
