import { describe, it, expect } from "vitest";
import { visibleRows } from "../../../../app/utils/variableGrid/visibleRows";
import type {
  Count,
  IGridFilters,
  IGridVariable,
  ITopic,
} from "../../../../types/variableGrid";

const topics: ITopic[] = [
  { name: "Lifestyle" },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Smoking", parent: { name: "Lifestyle" } },
  { name: "Anthropometry" },
];

const variables: IGridVariable[] = [
  {
    name: "fruit_intake",
    label: "Fruit intake",
    description: "Portions of fruit per day",
    originalLanguageDescription: "Porties fruit per dag",
    keywords: [{ name: "Diet" }],
    permittedValues: [{ value: "1", label: "Never" }],
  },
  {
    name: "smoker",
    label: "Current smoker",
    keywords: [{ name: "Smoking" }],
    permittedValues: [{ value: "1", label: "Yes, daily" }],
  },
  {
    name: "bmi",
    label: "Body mass index",
    keywords: [{ name: "Anthropometry" }, { name: "Lifestyle" }],
  },
  { name: "plain" },
];

const n: Count = { kind: "count", n: 5 };
const below: Count = { kind: "belowThreshold" };
const none: Count = { kind: "noData" };

const counts = {
  total: n as Exclude<Count, { kind: "noData" }>,
  cells: new Map<string, Map<string, Count>>([
    [
      "fruit_intake",
      new Map<string, Count>([
        ["e1", n],
        ["e2", none],
      ]),
    ],
    [
      "smoker",
      new Map<string, Count>([
        ["e1", none],
        ["e2", none],
      ]),
    ],
    [
      "bmi",
      new Map<string, Count>([
        ["e1", below],
        ["e2", none],
      ]),
    ],
    [
      "plain",
      new Map<string, Count>([
        ["e1", none],
        ["e2", n],
      ]),
    ],
  ]),
};

const base: IGridFilters = {
  search: "",
  exact: false,
  topics,
  collectionEvents: ["e1", "e2"],
  hideWithoutData: false,
};

const names = (filters: Partial<IGridFilters>) =>
  visibleRows(variables, { ...base, ...filters }).map((v) => v.name);

const all = ["fruit_intake", "smoker", "bmi", "plain"];

describe("visibleRows", () => {
  it("returns every row when no filter is active", () => {
    expect(names({})).toEqual(all);
  });

  describe("search", () => {
    it.each([
      ["a name", "fruit_intake", ["fruit_intake"]],
      ["a label, ignoring case", "CURRENT", ["smoker"]],
      ["a description", "portions of", ["fruit_intake"]],
      ["a value label", "yes, daily", ["smoker"]],
      ["an original language description", "porties", ["fruit_intake"]],
      ["part of a word", "ruit", ["fruit_intake"]],
      ["a term with spaces around it, trimmed", "  bmi ", ["bmi"]],
      ["nothing under 3 characters, so no filter", "sm", all],
    ])("matches %s", (_case, search, expected) => {
      expect(names({ search })).toEqual(expected);
    });

    it.each([
      ["a name", "fruit_intake", ["fruit_intake"]],
      ["a label, ignoring case", "CURRENT", ["smoker"]],
      ["part of a word", "ruit", ["fruit_intake"]],
      ["not a description", "portions", []],
      ["not an original language description", "porties", []],
      ["not a value label", "never", []],
    ])("in exact mode matches %s", (_case, search, expected) => {
      expect(names({ search, exact: true })).toEqual(expected);
    });
  });

  describe("topic", () => {
    it.each([
      ["a leaf topic", "Diet", ["fruit_intake"]],
      [
        "a parent topic with its child topics",
        "Lifestyle",
        ["fruit_intake", "smoker", "bmi"],
      ],
      [
        "the second topic of a variable under two topics",
        "Anthropometry",
        ["bmi"],
      ],
    ])("selects %s", (_case, topic, expected) => {
      expect(names({ topic })).toEqual(expected);
    });
  });

  describe("hide variables without data", () => {
    it("hides rows with no count in the picked collection events", () => {
      expect(names({ hideWithoutData: true, counts })).toEqual([
        "fruit_intake",
        "bmi",
        "plain",
      ]);
    });

    it("only looks at the picked collection events", () => {
      expect(
        names({ hideWithoutData: true, counts, collectionEvents: ["e2"] })
      ).toEqual(["plain"]);
    });

    it("hides every row when no collection event is picked", () => {
      expect(
        names({ hideWithoutData: true, counts, collectionEvents: [] })
      ).toEqual([]);
    });

    it("keeps all rows while counts are loading", () => {
      expect(names({ hideWithoutData: true })).toEqual(all);
    });

    it("keeps all rows when the switch is off", () => {
      expect(names({ counts })).toEqual(all);
    });
  });

  it("combines filters", () => {
    expect(names({ search: "intake", topic: "Lifestyle" })).toEqual([
      "fruit_intake",
    ]);
  });
});
