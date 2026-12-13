import { describe, it, expect } from "vitest";
import {
  FRESH_TOPICS,
  OTHER_TOPIC,
  cellFromKey,
  cellKey,
  expandedTopics,
  formatNumber,
  openTopicAlongside,
  openTopicState,
  otherGroupName,
  searchExpanded,
  parentCollapseKey,
  tableRows,
  toggleTopicState,
  type ITopicOpen,
  variableKey,
  visibleCollectionEvents,
  visibleRows,
} from "../../../../app/utils/variableGrid/rows";
import type {
  Count,
  IGridFilters,
  IGridVariable,
  ITopic,
} from "../../../../types/variableGrid";

describe("formatNumber", () => {
  it.each([
    [999, "999"],
    [1000, "1k"],
    [1150, "1.2k"],
    [16700, "16.7k"],
    [167000, "167k"],
  ])("shows %i as %s", (n, shown) => {
    expect(formatNumber(n)).toBe(shown);
  });
});

describe("cellKey", () => {
  describe("cellKey", () => {
    it("is the JSON of the variable and collection event pair", () => {
      expect(
        cellKey({ variable: { table: "t", name: "a" }, collectionEvent: "b" })
      ).toBe('{"variable":{"table":"t","name":"a"},"collectionEvent":"b"}');
    });

    it("keeps pairs apart when names contain separators", () => {
      expect(
        cellKey({ variable: { table: "t", name: "a|b" }, collectionEvent: "c" })
      ).not.toBe(
        cellKey({ variable: { table: "t", name: "a" }, collectionEvent: "b|c" })
      );
    });
  });

  describe("variableKey", () => {
    it("keeps same-named variables of different tables apart", () => {
      expect(variableKey({ table: "t1", name: "x" })).not.toBe(
        variableKey({ table: "t2", name: "x" })
      );
    });

    it("keeps a table and name apart when they contain separators", () => {
      expect(variableKey({ table: "a", name: "b|c" })).not.toBe(
        variableKey({ table: "a|b", name: "c" })
      );
    });
  });

  describe("cellFromKey", () => {
    it("reads back what cellKey wrote", () => {
      const cell = {
        variable: { table: "t", name: "a|b" },
        collectionEvent: '"c"',
      };
      expect(cellFromKey(cellKey(cell))).toEqual(cell);
    });

    it("throws on a key that is not a cell", () => {
      expect(() =>
        cellFromKey('{"variable":"x","collectionEvent":"e"}')
      ).toThrow();
    });
  });
});

describe("tableRows", () => {
  const v = (
    name: string,
    topics: string[],
    parentVariable?: string
  ): IGridVariable => ({
    table: { name: "T" },
    name,
    keywords: topics.map((t) => ({ name: t })),
    ...(parentVariable ? { parentVariable: { name: parentVariable } } : {}),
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
        : `${r.kind}:${r.kind === "topic" ? r.topic : r.parent}@${r.depth}`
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

    it("puts a parent variable among the variables of its topic as one parent row", () => {
      const vars = [
        v("a", ["Lifestyle"], "S"),
        v("b", ["Lifestyle"]),
        v("c", ["Lifestyle"], "S"),
      ];
      const collapsed = new Set([parentCollapseKey("Lifestyle", "S")]);
      expect(describeRows(tableRows(vars, topics, none, collapsed))).toEqual([
        "topic:Lifestyle@0",
        "parent:S@1",
        "b@Lifestyle",
      ]);
      expect(describeRows(tableRows(vars, topics, none, none))).toEqual([
        "topic:Lifestyle@0",
        "parent:S@1",
        "a@Lifestyle",
        "c@Lifestyle",
        "b@Lifestyle",
      ]);
    });

    it("indents the members of an opened parent one step deeper than the parent row", () => {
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
        ["parent", 1],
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
        "every own variable of the topic, in a parent or not, moves to the group",
        [v("age", ["Health"]), v("w", ["Health"], "S"), v("bp", ["Heart"])],
        new Set(["Heart", O]),
        ["topic:Health@0", "topic:Heart@1", `topic:${O}@1`],
      ],
      [
        "an opened group lists the parent variables among the variables",
        [v("age", ["Health"]), v("w", ["Health"], "S")],
        new Set(["Heart"]),
        [
          "topic:Health@0",
          `topic:${O}@1`,
          `header:${O}@1`,
          `age@${O}`,
          "parent:S@2",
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
});

describe("visibleRows", () => {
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
      const selectedOnly = new Set([
        cellOf("bmi", "e1"),
        cellOf("smoker", "e1"),
      ]);
      expect(names({ selectedOnly, search: "current" })).toEqual(["smoker"]);
    });

    it("is off when the filter is absent", () => {
      expect(names({ selectedOnly: undefined })).toEqual(all);
    });

    it.each([
      ["one event", [cellOf("bmi", "e2")], ["e2"]],
      [
        "both events",
        [cellOf("bmi", "e1"), cellOf("plain", "e2")],
        ["e1", "e2"],
      ],
      ["none", [], []],
    ])(
      "keeps only collection events with a selected cell: %s",
      (_c, cells, expected) => {
        const filters = { ...base, selectedOnly: new Set(cells) };
        expect(visibleCollectionEvents(variables, filters)).toEqual(expected);
      }
    );
  });

  describe("search matches topic headings", () => {
    it.each([
      ["a topic name adds its variables", "Smoking", ["smoker"]],
      [
        "a parent topic adds its children's variables",
        "lifestyle",
        ["fruit_intake", "smoker", "bmi"],
      ],
      ["variable text still matches", "bmi", ["bmi"]],
      ["under 3 characters stays no filter", "Di", all],
      ["a term in no variable and no topic matches nothing", "zzzz", []],
    ])("%s", (_case, search, expected) => {
      expect(names({ search })).toEqual(expected);
    });

    it.each([
      ["by label, non-exact", "healthy eating", false],
      ["by label, exact", "healthy eating", true],
      ["by name, exact", "diet", true],
    ])("matches a topic %s", (_case, search, exact) => {
      const labelled = topicTree.map((t) =>
        t.name === "Diet" ? { ...t, label: "Healthy eating" } : t
      );
      expect(names({ search, exact, topicTree: labelled })).toEqual([
        "fruit_intake",
      ]);
    });

    it("does not match a topic by its definition", () => {
      const defined = topicTree.map((t) =>
        t.name === "Diet" ? { ...t, definition: "healthy eating" } : t
      );
      expect(names({ search: "healthy", topicTree: defined })).toEqual([]);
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
  });
});

describe("topicOpenState", () => {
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
      [
        "a subtopic of a second open main topic opens without closing the first",
        state("B", "A"),
        "A2",
        false,
        "B",
        ["A", "A2", "A2x"],
      ],
      [
        "closing a second open main topic closes what is below it",
        state("A", "A1", "B", "B1"),
        "B",
        true,
        "A",
        ["A1"],
      ],
      [
        "closing the main topic keeps a second open main topic",
        state("A", "A1", "B", "B1"),
        "A",
        true,
        null,
        ["B", "B1"],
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

  describe("openTopicAlongside", () => {
    it.each([
      [
        "opens the next main topic and keeps the open one",
        state("A", "A1"),
        "B",
        "A",
        ["A1", "B", "B1"],
      ],
      [
        "opens a subtopic of the open main topic like a heading click",
        state("A", "A1"),
        "A2",
        "A",
        ["A1", "A2", "A2x"],
      ],
      [
        "becomes the main topic when none is open, keeping other open ones",
        state(null, "B", "B1"),
        "C",
        "C",
        ["B", "B1"],
      ],
    ])("%s", (_case, from, topic, main, opened) => {
      const next = openTopicAlongside(from, topic, topics, order, undefined);
      expect(next.main).toBe(main);
      expect(sorted(next.opened)).toEqual(opened);
    });
  });

  it("expands a second open main topic with its open subtopics", () => {
    expect(
      sorted(
        expandedTopics(state("A", "A1", "B", "B1"), undefined, topics, all)
      )
    ).toEqual(["A", "A1", "B", "B1"]);
    expect(
      sorted(
        expandedTopics(state(null, "B", "B1", "A1"), undefined, topics, all)
      )
    ).toEqual(["B", "B1"]);
  });
});
