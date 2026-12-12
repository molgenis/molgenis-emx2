import { describe, it, expect } from "vitest";
import { variableKey } from "../../../../app/utils/variableGrid/cellKey";
import {
  visibleCollectionEvents,
  visibleRows,
} from "../../../../app/utils/variableGrid/visibleRows";
import type {
  Count,
  IGridFilters,
  IGridVariable,
  ITopic,
} from "../../../../types/variableGrid";

const ref = (name: string, table = "T") => ({ table, name });

const topicTree: ITopic[] = [
  { name: "Lifestyle" },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Smoking", parent: { name: "Lifestyle" } },
  { name: "Anthropometry" },
];

const variables: IGridVariable[] = [
  {
    table: { name: "T" },
    name: "fruit_intake",
    label: "Fruit intake",
    description: "Portions of fruit per day",
    originalLanguageDescription: "Porties fruit per dag",
    keywords: [{ name: "Diet" }],
    permittedValues: [{ value: "1", label: "Never" }],
  },
  {
    table: { name: "T" },
    name: "smoker",
    label: "Current smoker",
    keywords: [{ name: "Smoking" }],
    permittedValues: [{ value: "1", label: "Yes, daily" }],
  },
  {
    table: { name: "T" },
    name: "bmi",
    label: "Body mass index",
    keywords: [{ name: "Anthropometry" }, { name: "Lifestyle" }],
  },
  { table: { name: "T" }, name: "plain" },
];

const n: Count = { kind: "count", n: 5 };
const below: Count = { kind: "belowThreshold" };
const none: Count = { kind: "noData" };

const counts = {
  total: n as Exclude<Count, { kind: "noData" }>,
  cells: new Map<string, Map<string, Count>>([
    [
      variableKey(ref("fruit_intake")),
      new Map<string, Count>([
        ["e1", n],
        ["e2", none],
      ]),
    ],
    [
      variableKey(ref("smoker")),
      new Map<string, Count>([
        ["e1", none],
        ["e2", none],
      ]),
    ],
    [
      variableKey(ref("bmi")),
      new Map<string, Count>([
        ["e1", below],
        ["e2", none],
      ]),
    ],
    [
      variableKey(ref("plain")),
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
  topics: [],
  topicTree,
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
      ["a leaf topic", ["Diet"], ["fruit_intake"]],
      [
        "a parent topic with its child topics",
        ["Lifestyle"],
        ["fruit_intake", "smoker", "bmi"],
      ],
      [
        "the second topic of a variable under two topics",
        ["Anthropometry"],
        ["bmi"],
      ],
      [
        "the union of several topics",
        ["Diet", "Anthropometry"],
        ["fruit_intake", "bmi"],
      ],
      ["no topic selected, so no filter", [], all],
    ])("selects %s", (_case, topics, expected) => {
      expect(names({ topics })).toEqual(expected);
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
    expect(names({ search: "intake", topics: ["Lifestyle"] })).toEqual([
      "fruit_intake",
    ]);
  });

  describe("visibleCollectionEvents", () => {
    const events = (f: Partial<IGridFilters>, rows = variables) =>
      visibleCollectionEvents(rows, { ...base, ...f });

    it("returns the picked events when empty columns are kept", () => {
      expect(events({ counts })).toEqual(["e1", "e2"]);
    });

    it("drops picked events without data in any visible row", () => {
      expect(
        events({ hideWithoutData: true, counts }, [variables[0]!])
      ).toEqual(["e1"]);
    });

    it("keeps an event that has data in some visible row", () => {
      expect(events({ hideWithoutData: true, counts })).toEqual(["e1", "e2"]);
    });

    it("never adds an event that is not picked", () => {
      expect(
        events({ hideWithoutData: true, counts, collectionEvents: ["e2"] })
      ).toEqual(["e2"]);
    });

    it("keeps the picked events while counts are loading", () => {
      expect(events({ hideWithoutData: true })).toEqual(["e1", "e2"]);
    });
  });

  describe("variables with the same name in different tables", () => {
    const twins: IGridVariable[] = [
      { table: { name: "T1" }, name: "x" },
      { table: { name: "T2" }, name: "x" },
    ];
    const twinCounts = {
      total: n as Exclude<Count, { kind: "noData" }>,
      cells: new Map<string, Map<string, Count>>([
        [variableKey(ref("x", "T1")), new Map([["e1", none]])],
        [variableKey(ref("x", "T2")), new Map([["e1", n]])],
      ]),
    };
    const filters = {
      ...base,
      hideWithoutData: true,
      counts: twinCounts,
      collectionEvents: ["e1"],
    };

    it("hides the row without data and keeps the other", () => {
      expect(visibleRows(twins, filters).map((v) => v.table.name)).toEqual([
        "T2",
      ]);
    });

    it("judges an empty column on the right table", () => {
      expect(visibleCollectionEvents([twins[0]!], filters)).toEqual([]);
      expect(visibleCollectionEvents([twins[1]!], filters)).toEqual(["e1"]);
    });
  });
});
