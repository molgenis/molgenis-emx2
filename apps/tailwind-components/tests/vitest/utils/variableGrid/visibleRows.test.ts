import { describe, it, expect } from "vitest";
import {
  cellKey,
  variableKey,
} from "../../../../app/utils/variableGrid/cellKey";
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

const cellOf = (name: string, collectionEvent: string) =>
  cellKey({ variable: ref(name), collectionEvent });

describe("selected only", () => {
  it.each([
    ["no selection", [], []],
    ["one cell", [cellOf("bmi", "e1")], ["bmi"]],
    [
      "two rows, in grid order",
      [cellOf("plain", "e2"), cellOf("fruit_intake", "e1")],
      ["fruit_intake", "plain"],
    ],
    ["a cell of a row that does not exist", [cellOf("ghost", "e1")], []],
  ])("keeps only rows with a selected cell: %s", (_case, cells, expected) => {
    expect(names({ selectedOnly: new Set(cells) })).toEqual(expected);
  });

  it("keeps the other filters", () => {
    const selectedOnly = new Set([cellOf("bmi", "e1"), cellOf("smoker", "e1")]);
    expect(names({ selectedOnly, search: "current" })).toEqual(["smoker"]);
  });

  it("is off when the filter is absent", () => {
    expect(names({ selectedOnly: undefined })).toEqual(all);
  });

  it.each([
    ["one event", [cellOf("bmi", "e2")], ["e2"]],
    ["both events", [cellOf("bmi", "e1"), cellOf("plain", "e2")], ["e1", "e2"]],
    ["none", [], []],
  ])(
    "keeps only collection events with a selected cell: %s",
    (_c, cells, expected) => {
      const filters = { ...base, selectedOnly: new Set(cells) };
      expect(visibleCollectionEvents(variables, filters)).toEqual(expected);
    }
  );
});

describe("search also matches topic names", () => {
  it.each([
    ["off: a topic name matches nothing", "Smoking", false, []],
    ["on: a topic name adds its variables", "Smoking", true, ["smoker"]],
    [
      "on: a parent topic adds its children's variables",
      "lifestyle",
      true,
      ["fruit_intake", "smoker", "bmi"],
    ],
    ["off: a parent topic name matches only text", "lifestyle", false, []],
    ["on: still matches variable text", "bmi", true, ["bmi"]],
    ["on: under 3 characters stays no filter", "Di", true, all],
    ["on: a term that matches no topic or variable", "zzzz", true, []],
  ])("%s", (_case, search, matchTopics, expected) => {
    expect(names({ search, matchTopics })).toEqual(expected);
  });

  it.each([
    ["by label, non-exact", "healthy eating", false],
    ["by label, exact", "healthy eating", true],
    ["by name, exact", "diet", true],
  ])("matches a topic %s", (_case, search, exact) => {
    const labelled = topicTree.map((t) =>
      t.name === "Diet" ? { ...t, label: "Healthy eating" } : t
    );
    expect(
      names({ search, exact, matchTopics: true, topicTree: labelled })
    ).toEqual(["fruit_intake"]);
  });

  it("does not match a topic by its definition", () => {
    const defined = topicTree.map((t) =>
      t.name === "Diet" ? { ...t, definition: "healthy eating" } : t
    );
    expect(
      names({ search: "healthy", matchTopics: true, topicTree: defined })
    ).toEqual([]);
  });

  it("adds a topic's variables to the variable matches", () => {
    expect(names({ search: "fruit", matchTopics: true })).toEqual([
      "fruit_intake",
    ]);
    expect(names({ search: "diet", matchTopics: true })).toEqual([
      "fruit_intake",
    ]);
  });
});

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
