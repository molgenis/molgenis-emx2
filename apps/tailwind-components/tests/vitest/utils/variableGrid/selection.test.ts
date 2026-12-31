import { describe, it, expect } from "vitest";
import { cellKey, variableKey } from "../../../../app/utils/variableGrid/rows";
import {
  cellsInScope,
  groupCart,
  stateOf,
  toggleKeys,
} from "../../../../app/utils/variableGrid/selection";
import type {
  CheckState,
  Count,
  IGridVariable,
  IGridView,
  ITopic,
  SelectionScope,
} from "../../../../types/variableGrid";

describe("selection", () => {
  const toggle = (
    sel: ReadonlySet<string>,
    scope: SelectionScope,
    v: IGridView
  ) => toggleKeys(sel, cellsInScope(scope, v).map(cellKey));
  const check = (
    sel: ReadonlySet<string>,
    scope: SelectionScope,
    v: IGridView
  ) => stateOf(sel, cellsInScope(scope, v).map(cellKey));
  const ref = (name: string, table = "T") => ({ table, name });

  const n: Count = { kind: "count", n: 3 };
  const below: Count = { kind: "belowThreshold" };
  const none: Count = { kind: "noData" };

  const topics: ITopic[] = [
    { name: "Lifestyle" },
    { name: "Diet", parent: { name: "Lifestyle" } },
    { name: "Anthropometry" },
  ];

  const variables: IGridVariable[] = [
    {
      table: { name: "T" },
      name: "fruit",
      keywords: [{ name: "Diet" }],
      parentVariable: { name: "S1" },
    },
    {
      table: { name: "T" },
      name: "bmi",
      keywords: [{ name: "Anthropometry" }, { name: "Lifestyle" }],
    },
    {
      table: { name: "T" },
      name: "hidden",
      keywords: [{ name: "Diet" }],
      parentVariable: { name: "S1" },
    },
    { table: { name: "T" }, name: "empty", keywords: [{ name: "Diet" }] },
  ];

  const cells = new Map<string, Map<string, Count>>([
    [
      variableKey(ref("fruit")),
      new Map<string, Count>([
        ["e1", n],
        ["e2", below],
        ["e3", n],
      ]),
    ],
    [
      variableKey(ref("bmi")),
      new Map<string, Count>([
        ["e1", n],
        ["e2", n],
        ["e3", none],
      ]),
    ],
    [
      variableKey(ref("hidden")),
      new Map<string, Count>([
        ["e1", n],
        ["e2", n],
        ["e3", n],
      ]),
    ],
    [variableKey(ref("empty")), new Map([["e1", none]])],
  ]);

  const view: IGridView = {
    variables,
    topics,
    collectionEvents: ["e1", "e2", "e3"],
    visibleVariables: new Set(
      ["fruit", "bmi", "empty"].map((n) => variableKey(ref(n)))
    ),
    visibleCollectionEvents: new Set(["e1", "e2"]),
    counts: { total: { kind: "count", n: 10 }, cells },
  };

  const key = (variable: string, collectionEvent: string) =>
    cellKey({ variable: ref(variable), collectionEvent });
  const inScope = (scope: SelectionScope) =>
    cellsInScope(scope, view).map(cellKey).sort();

  describe("cellsInScope", () => {
    it.each<[string, SelectionScope, string[]]>([
      [
        "a cell with a count",
        {
          kind: "cell",
          cell: { variable: ref("fruit"), collectionEvent: "e1" },
        },
        [key("fruit", "e1")],
      ],
      [
        "a cell below threshold has data",
        {
          kind: "cell",
          cell: { variable: ref("fruit"), collectionEvent: "e2" },
        },
        [key("fruit", "e2")],
      ],
      [
        "a cell without data",
        {
          kind: "cell",
          cell: { variable: ref("empty"), collectionEvent: "e1" },
        },
        [],
      ],
      [
        "a cell in a hidden row",
        {
          kind: "cell",
          cell: { variable: ref("hidden"), collectionEvent: "e1" },
        },
        [],
      ],
      [
        "a row, over visible columns with data",
        { kind: "row", variable: ref("bmi") },
        [key("bmi", "e1"), key("bmi", "e2")],
      ],
      [
        "a row skips hidden columns",
        { kind: "row", variable: ref("fruit") },
        [key("fruit", "e1"), key("fruit", "e2")],
      ],
      [
        "a column skips hidden rows and cells without data",
        { kind: "column", collectionEvent: "e1" },
        [key("bmi", "e1"), key("fruit", "e1")],
      ],
      ["a hidden column", { kind: "column", collectionEvent: "e3" }, []],
      [
        "a topic covers its child topics and skips hidden rows",
        { kind: "topic", topic: "Lifestyle" },
        [
          key("bmi", "e1"),
          key("bmi", "e2"),
          key("fruit", "e1"),
          key("fruit", "e2"),
        ],
      ],
      [
        "the second topic of a variable under two topics",
        { kind: "topic", topic: "Anthropometry" },
        [key("bmi", "e1"), key("bmi", "e2")],
      ],
      [
        "one event inside a topic and its child topics",
        { kind: "topicEvent", topic: "Lifestyle", collectionEvent: "e1" },
        [key("bmi", "e1"), key("fruit", "e1")],
      ],
      [
        "one event inside a topic, skipping a hidden event",
        { kind: "topicEvent", topic: "Lifestyle", collectionEvent: "e3" },
        [],
      ],
      [
        "one event of a parent variable inside a topic",
        {
          kind: "parentEvent",
          topic: "Lifestyle",
          parent: "S1",
          collectionEvent: "e2",
        },
        [key("fruit", "e2")],
      ],
      [
        "one event of a parent that is not in the topic",
        {
          kind: "parentEvent",
          topic: "Anthropometry",
          parent: "S1",
          collectionEvent: "e1",
        },
        [],
      ],
      [
        "a parent variable, skipping hidden rows",
        { kind: "parent", parent: "S1" },
        [key("fruit", "e1"), key("fruit", "e2")],
      ],
      [
        "all",
        { kind: "all" },
        [
          key("bmi", "e1"),
          key("bmi", "e2"),
          key("fruit", "e1"),
          key("fruit", "e2"),
        ],
      ],
      [
        "everything, ignoring hiding but needing data",
        { kind: "everything" },
        [
          key("bmi", "e1"),
          key("bmi", "e2"),
          key("fruit", "e1"),
          key("fruit", "e2"),
          key("fruit", "e3"),
          key("hidden", "e1"),
          key("hidden", "e2"),
          key("hidden", "e3"),
        ].sort(),
      ],
    ])("%s", (_case, scope, expected) => {
      expect(inScope(scope)).toEqual(expected);
    });
  });

  describe("toggling a scope", () => {
    const row: SelectionScope = { kind: "row", variable: ref("bmi") };

    it("selects every cell of a scope that is not fully selected", () => {
      const next = toggle(new Set(), row, view);
      expect([...next].sort()).toEqual([key("bmi", "e1"), key("bmi", "e2")]);
    });

    it("completes a partly selected scope", () => {
      const next = toggle(new Set([key("bmi", "e1")]), row, view);
      expect(check(next, row, view)).toBe("checked");
    });

    it("clears a fully selected scope and keeps other cells", () => {
      const other = key("fruit", "e1");
      const next = toggle(
        new Set([key("bmi", "e1"), key("bmi", "e2"), other]),
        row,
        view
      );
      expect([...next]).toEqual([other]);
    });

    it("does not change its input", () => {
      const input = new Set<string>();
      toggle(input, row, view);
      expect(input.size).toBe(0);
    });

    it("a variable under two topics shares one selection", () => {
      const next = toggle(
        new Set(),
        { kind: "topic", topic: "Anthropometry" },
        view
      );
      expect(check(next, row, view)).toBe("checked");
      expect(check(next, { kind: "topic", topic: "Lifestyle" }, view)).toBe(
        "indeterminate"
      );
    });

    it("everything selects hidden rows too", () => {
      const next = toggle(new Set(), { kind: "everything" }, view);
      expect(next.has(key("hidden", "e3"))).toBe(true);
    });

    it.each<[string, string[], CheckState]>([
      ["unchecked when nothing is selected", [], "unchecked"],
      [
        "indeterminate when partly selected",
        [key("bmi", "e1")],
        "indeterminate",
      ],
      [
        "checked when all are selected",
        [key("bmi", "e1"), key("bmi", "e2")],
        "checked",
      ],
    ])("is %s", (_case, selected, expected) => {
      expect(check(new Set(selected), row, view)).toBe(expected);
    });

    it("is unchecked for a scope without cells", () => {
      expect(
        check(
          new Set([key("bmi", "e1")]),
          { kind: "column", collectionEvent: "e3" },
          view
        )
      ).toBe("unchecked");
    });

    describe("a selection that is later hidden", () => {
      const selected = new Set([key("hidden", "e1"), key("bmi", "e1")]);

      it("stays in the selection when another scope is toggled", () => {
        const next = toggle(selected, row, view);
        expect(next.has(key("hidden", "e1"))).toBe(true);
      });

      it("does not count towards the state of visible scopes", () => {
        expect(
          check(new Set([key("hidden", "e1")]), { kind: "all" }, view)
        ).toBe("unchecked");
      });
    });
  });

  describe("variables with the same name in different tables", () => {
    const twin = (table: string) => ({
      table: { name: table },
      name: "x",
      keywords: [{ name: "Diet" }],
    });
    const twinView: IGridView = {
      variables: [twin("T1"), twin("T2")],
      topics,
      collectionEvents: ["e1"],
      visibleVariables: new Set([
        variableKey(ref("x", "T1")),
        variableKey(ref("x", "T2")),
      ]),
      visibleCollectionEvents: new Set(["e1"]),
      counts: {
        total: n,
        cells: new Map([
          [variableKey(ref("x", "T1")), new Map([["e1", n]])],
          [variableKey(ref("x", "T2")), new Map([["e1", n]])],
        ]),
      },
    };
    const rowOf = (table: string): SelectionScope => ({
      kind: "row",
      variable: ref("x", table),
    });
    const keyOf = (table: string) =>
      cellKey({ variable: ref("x", table), collectionEvent: "e1" });

    it("a row covers only its own table", () => {
      expect(cellsInScope(rowOf("T1"), twinView).map(cellKey)).toEqual([
        keyOf("T1"),
      ]);
    });

    it("selecting one leaves the other unchecked", () => {
      const next = toggle(new Set(), rowOf("T1"), twinView);
      expect(check(next, rowOf("T1"), twinView)).toBe("checked");
      expect(check(next, rowOf("T2"), twinView)).toBe("unchecked");
    });

    it("a topic covers both", () => {
      const next = toggle(
        new Set(),
        { kind: "topic", topic: "Diet" },
        twinView
      );
      expect([...next].sort()).toEqual([keyOf("T1"), keyOf("T2")]);
    });

    it("hiding one leaves the other in scope", () => {
      const hidden = {
        ...twinView,
        visibleVariables: new Set([variableKey(ref("x", "T2"))]),
      };
      expect(cellsInScope({ kind: "all" }, hidden).map(cellKey)).toEqual([
        keyOf("T2"),
      ]);
    });
  });
});

describe("groupCart", () => {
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
          variables: [
            { variable: ref("fruit"), collectionEvents: ["e1", "e2"] },
          ],
        },
      ]);
    });

    it("lists the child variables of a parent variable, not the parent", () => {
      const inSet: IGridVariable[] = ["a", "b"].map((name) => ({
        table: { name: "T" },
        name,
        keywords: [{ name: "Anthropometry" }],
        parentVariable: { name: "Body" },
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
    ])(
      "puts a variable that %s in a last group without a topic",
      (_c, name) => {
        const groups = cart(sel([name, "e1"], ["fruit", "e1"]));
        expect(groups.map((g) => g.topic)).toEqual(["Diet", undefined]);
        expect(groups[1]!.variables).toEqual([
          { variable: ref(name), collectionEvents: ["e1"] },
        ]);
      }
    );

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
});
