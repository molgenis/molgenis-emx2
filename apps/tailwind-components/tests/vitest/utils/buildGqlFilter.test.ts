import { describe, it, expect } from "vitest";
import { buildGraphQLFilter } from "../../../app/utils/buildGqlFilter";
import type { ColumnMetadata } from "../../../../metadata-utils/src/types";
import type { IFilterValue } from "../../../types/filters";
import { stringColumn as nameColumn, makeColumn } from "../fixtures/columns";

const orderColumn: ColumnMetadata = makeColumn({
  id: "order",
  columnType: "REF",
  label: "Order",
  refTableId: "Order",
});
const userColumn: ColumnMetadata = makeColumn({
  id: "user",
  columnType: "REF",
  label: "User",
  refTableId: "User",
});

describe("buildGraphQLFilter", () => {
  it("builds nested filter for 3-level path", () => {
    const columns: ColumnMetadata[] = [orderColumn];
    const filters = new Map<string, IFilterValue>([
      ["order.pet.category", { operator: "equals", value: { name: "dogs" } }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      order: { pet: { category: { name: { equals: ["dogs"] } } } },
    });
  });

  it("builds nested filter for 2-level path", () => {
    const columns: ColumnMetadata[] = [orderColumn];
    const filters = new Map<string, IFilterValue>([
      ["order.status", { operator: "like", value: ["active"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      order: { status: { like: ["active"] } },
    });
  });

  it("builds nested filter for 4-level path", () => {
    const columns: ColumnMetadata[] = [userColumn];
    const filters = new Map<string, IFilterValue>([
      [
        "user.address.city.country",
        { operator: "equals", value: { name: "Netherlands" } },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      user: {
        address: {
          city: { country: { name: { equals: ["Netherlands"] } } },
        },
      },
    });
  });

  it("combines multiple nested filters at different depths", () => {
    const columns: ColumnMetadata[] = [orderColumn, userColumn];
    const filters = new Map<string, IFilterValue>([
      ["order.pet.category", { operator: "equals", value: { name: "dogs" } }],
      ["user.name", { operator: "like", value: ["John"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      order: { pet: { category: { name: { equals: ["dogs"] } } } },
      user: { name: { like: ["John"] } },
    });
  });

  it("handles nested filters with between operator", () => {
    const columns: ColumnMetadata[] = [orderColumn];
    const filters = new Map<string, IFilterValue>([
      ["order.price", { operator: "between", value: [[10, 100]] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      order: { price: { between: [10, 100] } },
    });
  });

  it("handles nested filters with equals operator for ref arrays", () => {
    const columns: ColumnMetadata[] = [orderColumn];
    const filters = new Map<string, IFilterValue>([
      [
        "order.pet.category",
        {
          operator: "equals",
          value: [{ name: "dogs" }, { name: "cats" }],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      order: {
        pet: { category: { name: { equals: ["dogs", "cats"] } } },
      },
    });
  });

  it("ignores filters for unknown root columns", () => {
    const columns: ColumnMetadata[] = [orderColumn];
    const filters = new Map<string, IFilterValue>([
      ["unknown.pet.category", { operator: "equals", value: { name: "dogs" } }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({});
  });

  it("builds simple filter without nesting", () => {
    const columns: ColumnMetadata[] = [nameColumn];
    const filters = new Map<string, IFilterValue>([
      ["name", { operator: "like", value: ["John"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      name: { like: ["John"] },
    });
  });

  it("includes search in filter", () => {
    const columns: ColumnMetadata[] = [nameColumn];
    const filters = new Map<string, IFilterValue>([
      ["name", { operator: "like", value: ["John"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "search term");
    expect(result).toEqual({
      _search: "search term",
      name: { like: ["John"] },
    });
  });

  it.each([
    ["one value", ["dog"], ["dog"]],
    ["two values", ["dog", "cat"], ["dog", "cat"]],
    ["a phrase with spaces stays one value", ["cat dog"], ["cat dog"]],
    ["plus is a literal character", ["dog+cat"], ["dog+cat"]],
    [
      "values are trimmed and blanks dropped",
      [" dog ", "", "  ", "cat"],
      ["dog", "cat"],
    ],
    ["duplicates are sent as typed", ["dog", "dog"], ["dog", "dog"]],
  ])("like: %s", (_name, input, expected) => {
    const filters = new Map<string, IFilterValue>([
      ["name", { operator: "like", value: input }],
    ]);
    expect(buildGraphQLFilter(filters, [nameColumn], "")).toEqual({
      name: { like: expected },
    });
  });

  it("like with only blank values produces no filter entry", () => {
    const filters = new Map<string, IFilterValue>([
      ["name", { operator: "like", value: ["", "  "] }],
    ]);
    expect(buildGraphQLFilter(filters, [nameColumn], "")).toEqual({});
  });

  it("like on a nested path puts the list under the path", () => {
    const filters = new Map<string, IFilterValue>([
      ["order.pet.name", { operator: "like", value: ["dog", "cat"] }],
    ]);
    expect(buildGraphQLFilter(filters, [orderColumn], "")).toEqual({
      order: { pet: { name: { like: ["dog", "cat"] } } },
    });
  });

  it.each([
    ["notNull", { name: { is_null: false } }],
    ["isNull", { name: { is_null: true } }],
  ] as const)("builds %s filter", (operator, expected) => {
    const columns: ColumnMetadata[] = [nameColumn];
    const filters = new Map<string, IFilterValue>([
      ["name", { operator, value: null }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual(expected);
  });

  it("passes UUID equals filter through", () => {
    const columns: ColumnMetadata[] = [
      { id: "id", columnType: "UUID", label: "ID" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["id", { operator: "equals", value: "550e8400" }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ id: { equals: "550e8400" } });
  });

  it("unwraps ref objects for 'equals' operator with array of objects", () => {
    const columns: ColumnMetadata[] = [
      { id: "type", columnType: "REF", label: "Type", refTableId: "Type" },
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "type",
        { operator: "equals", value: [{ name: "org1" }, { name: "org2" }] },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ type: { name: { equals: ["org1", "org2"] } } });
  });

  it("keeps plain string values for 'equals' operator with array of strings", () => {
    const columns: ColumnMetadata[] = [
      { id: "type", columnType: "STRING", label: "Type" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["type", { operator: "equals", value: ["a", "b"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ type: { equals: ["a", "b"] } });
  });

  it("unwraps ref object for 'equals' operator", () => {
    const columns: ColumnMetadata[] = [
      {
        id: "category",
        columnType: "REF",
        label: "Category",
        refTableId: "Category",
      },
    ];
    const filters = new Map<string, IFilterValue>([
      ["category", { operator: "equals", value: [{ code: "A1" }] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ category: { code: { equals: ["A1"] } } });
  });

  it("uses _match_any_including_children for ONTOLOGY columns", () => {
    const columns: ColumnMetadata[] = [
      {
        id: "tags",
        columnType: "ONTOLOGY_ARRAY",
        label: "Tags",
        refTableId: "Tag",
      },
    ];
    const filters = new Map<string, IFilterValue>([
      ["tags", { operator: "equals", value: [{ name: "colors" }] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      tags: { _match_any_including_children: ["colors"] },
    });
  });

  it("uses _match_any_including_children for multiple ONTOLOGY values", () => {
    const columns: ColumnMetadata[] = [
      {
        id: "tags",
        columnType: "ONTOLOGY",
        label: "Tags",
        refTableId: "Tag",
      },
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "tags",
        {
          operator: "equals",
          value: [{ name: "green" }, { name: "blue" }],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      tags: { _match_any_including_children: ["green", "blue"] },
    });
  });

  it("uses _match_any_including_children for nested ontology with plain string values", () => {
    const filters = new Map<string, IFilterValue>();
    filters.set("collectionEvents.ageGroups", {
      operator: "equals",
      value: ["All ages"],
    });

    const columns: ColumnMetadata[] = [
      {
        id: "collectionEvents",
        columnType: "REF_ARRAY",
        label: "Collection Events",
      },
    ];

    const columnTypeMap = new Map([
      ["collectionEvents.ageGroups", "ONTOLOGY_ARRAY"],
    ]);

    const result = buildGraphQLFilter(filters, columns, "", columnTypeMap);
    expect(result).toEqual({
      collectionEvents: {
        ageGroups: { _match_any_including_children: ["All ages"] },
      },
    });
  });

  it("converts BOOL string 'true' to boolean equals true", () => {
    const columns: ColumnMetadata[] = [
      { id: "active", columnType: "BOOL", label: "Active" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["active", { operator: "equals", value: ["true"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ active: { equals: true } });
  });

  it("converts BOOL string 'false' to boolean equals false", () => {
    const columns: ColumnMetadata[] = [
      { id: "active", columnType: "BOOL", label: "Active" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["active", { operator: "equals", value: ["false"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ active: { equals: false } });
  });

  it("converts BOOL '_null_' to isNull filter", () => {
    const columns: ColumnMetadata[] = [
      { id: "active", columnType: "BOOL", label: "Active" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["active", { operator: "equals", value: ["_null_"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ active: { is_null: true } });
  });

  it("combines BOOL values and null into root-level _or filter", () => {
    const columns: ColumnMetadata[] = [
      { id: "active", columnType: "BOOL", label: "Active" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["active", { operator: "equals", value: ["true", "_null_"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      _or: [{ active: { equals: true } }, { active: { is_null: true } }],
    });
  });

  it("combines BOOL true and false into equals array", () => {
    const columns: ColumnMetadata[] = [
      { id: "active", columnType: "BOOL", label: "Active" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["active", { operator: "equals", value: ["true", "false"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ active: { equals: [true, false] } });
  });

  it.each([
    ["No", ["false"], { active: { equals: false } }],
    ["Yes and No", ["true", "false"], { active: { equals: [true, false] } }],
    ["Not set", ["_null_"], { active: { is_null: true } }],
    [
      "No and Not set",
      ["false", "_null_"],
      { _or: [{ active: { equals: false } }, { active: { is_null: true } }] },
    ],
  ])(
    "BOOL_ARRAY %s builds the same shape as BOOL",
    (_name, chosen, expected) => {
      const columns: ColumnMetadata[] = [
        { id: "active", columnType: "BOOL_ARRAY", label: "Active" },
      ];
      const filters = new Map<string, IFilterValue>([
        ["active", { operator: "equals", value: chosen }],
      ]);
      expect(buildGraphQLFilter(filters, columns, "")).toEqual(expected);
    }
  );

  it("uses equals with name key for RADIO with refTableId and plain string values", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "status",
        columnType: "RADIO",
        label: "Status",
        refTableId: "Status",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["status", { operator: "equals", value: ["active", "inactive"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      status: { equals: [{ name: "active" }, { name: "inactive" }] },
    });
  });

  it("uses equals with name key for CHECKBOX with refTableId and plain string values", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "color",
        columnType: "CHECKBOX",
        label: "Color",
        refTableId: "Colors",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["color", { operator: "equals", value: ["red", "blue"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      color: { equals: [{ name: "red" }, { name: "blue" }] },
    });
  });

  it("uses _or for RADIO with composite key objects (multi-value)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "status",
        columnType: "RADIO",
        label: "Status",
        refTableId: "Status",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "status",
        {
          operator: "equals",
          value: [
            { id: "A", code: "1" },
            { id: "B", code: "2" },
          ],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      status: {
        _or: [
          { id: { equals: "A" }, code: { equals: "1" } },
          { id: { equals: "B" }, code: { equals: "2" } },
        ],
      },
    });
  });

  it("uses _or for RADIO with composite key objects (single-value)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "category",
        columnType: "RADIO",
        label: "Category",
        refTableId: "Category",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "category",
        {
          operator: "equals",
          value: [{ name: "cat" }],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      category: {
        _or: [{ name: { equals: "cat" } }],
      },
    });
  });

  it("uses _or for CHECKBOX with composite key objects", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "tags",
        columnType: "CHECKBOX",
        label: "Tags",
        refTableId: "Tags",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "tags",
        {
          operator: "equals",
          value: [{ code: "X" }, { code: "Y" }],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      tags: {
        _or: [{ code: { equals: "X" } }, { code: { equals: "Y" } }],
      },
    });
  });

  it("uses _match_any for nested RADIO path", () => {
    const columns: ColumnMetadata[] = [orderColumn];
    const columnTypeMap = new Map([["order.status", "RADIO"]]);
    const filters = new Map<string, IFilterValue>([
      ["order.status", { operator: "equals", value: ["active"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "", columnTypeMap);
    expect(result).toEqual({
      order: { status: { _match_any: ["active"] } },
    });
  });

  it("generates equals filter for RADIO with refTableId", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "category",
        columnType: "RADIO",
        refTableId: "Category",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["category", { operator: "equals", value: ["cat", "dog"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns);
    expect(result).toEqual({
      category: { equals: [{ name: "cat" }, { name: "dog" }] },
    });
  });

  it("generates equals filter for CHECKBOX with refTableId", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "colors",
        columnType: "CHECKBOX",
        refTableId: "Colors",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["colors", { operator: "equals", value: ["red"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns);
    expect(result).toEqual({
      colors: { equals: [{ name: "red" }] },
    });
  });

  it("generates _match_any filter for RADIO without refTableId", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({ id: "status", columnType: "RADIO" }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["status", { operator: "equals", value: ["active"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns);
    expect(result).toEqual({ status: { _match_any: ["active"] } });
  });

  it("nested REF text path like: collectionEvents.name produces no double-name", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "collectionEvents",
        columnType: "REF_ARRAY",
        label: "Collection Events",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["collectionEvents.name", { operator: "like", value: ["asdf"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      collectionEvents: { name: { like: ["asdf"] } },
    });
  });

  it("nested REF text path equals: collectionEvents.name produces no double-name", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "collectionEvents",
        columnType: "REF_ARRAY",
        label: "Collection Events",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "collectionEvents.name",
        { operator: "equals", value: [{ name: "asdf" }] },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      collectionEvents: { name: { equals: ["asdf"] } },
    });
  });

  it("REF single-key plain string uses equals with name key (mirrors RADIO)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "category",
        columnType: "REF",
        label: "Category",
        refTableId: "Category",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["category", { operator: "equals", value: ["Cohort study"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      category: { equals: [{ name: "Cohort study" }] },
    });
  });

  it("REF composite key objects use _or (mirrors RADIO composite)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "category",
        columnType: "REF",
        label: "Category",
        refTableId: "Category",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "category",
        {
          operator: "equals",
          value: [
            { id: "A", code: "1" },
            { id: "B", code: "2" },
          ],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      category: {
        _or: [
          { id: { equals: "A" }, code: { equals: "1" } },
          { id: { equals: "B" }, code: { equals: "2" } },
        ],
      },
    });
  });

  it("REF_ARRAY single-key plain string uses equals with name key (mirrors RADIO)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "tags",
        columnType: "REF_ARRAY",
        label: "Tags",
        refTableId: "Tag",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["tags", { operator: "equals", value: ["human", "mouse"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      tags: { equals: [{ name: "human" }, { name: "mouse" }] },
    });
  });

  it("REFBACK single-key plain string uses equals with name key (mirrors RADIO)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "events",
        columnType: "REFBACK",
        label: "Events",
        refTableId: "Event",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["events", { operator: "equals", value: ["eventA"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      events: { equals: [{ name: "eventA" }] },
    });
  });

  it.each([
    [
      "two closed ranges",
      [
        [10, 20],
        [30, 40],
      ],
      [10, 20, 30, 40],
    ],
    [
      "open ranges keep null on the open side",
      [
        [10, null],
        [null, 5],
      ],
      [10, null, null, 5],
    ],
    [
      "a range with both sides empty is dropped",
      [
        [null, null],
        [30, 40],
      ],
      [30, 40],
    ],
    [
      "date ranges",
      [
        ["2024-01-01", "2024-02-01"],
        ["2025-01-01", null],
      ],
      ["2024-01-01", "2024-02-01", "2025-01-01", null],
    ],
  ] as const)(
    "between: %s send one flat even list",
    (_name, ranges, expected) => {
      const columns: ColumnMetadata[] = [
        { id: "age", columnType: "INT", label: "Age" },
      ];
      const filters = new Map<string, IFilterValue>([
        [
          "age",
          { operator: "between", value: ranges.map((r) => [...r]) as any },
        ],
      ]);
      expect(buildGraphQLFilter(filters, columns, "")).toEqual({
        age: { between: expected },
      });
    }
  );

  it("between with no ranges produces no filter entry", () => {
    const columns: ColumnMetadata[] = [
      { id: "age", columnType: "INT", label: "Age" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["age", { operator: "between", value: [] }],
    ]);
    expect(buildGraphQLFilter(filters, columns, "")).toEqual({});
  });

  it("between with [null, null] produces no filter entry", () => {
    const columns: ColumnMetadata[] = [
      { id: "age", columnType: "INT", label: "Age" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["age", { operator: "between", value: [[null, null]] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({});
  });

  it("equals with empty array produces { equals: [] }", () => {
    const columns: ColumnMetadata[] = [nameColumn];
    const filters = new Map<string, IFilterValue>([
      ["name", { operator: "equals", value: [] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ name: { equals: [] } });
  });

  it("H3: INT between [1, 10] produces { age: { between: [1, 10] } }", () => {
    const columns: ColumnMetadata[] = [
      { id: "age", columnType: "INT", label: "Age" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["age", { operator: "between", value: [[1, 10]] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ age: { between: [1, 10] } });
  });

  it("H3: NON_NEGATIVE_INT between [0, 100] produces { count: { between: [0, 100] } }", () => {
    const columns: ColumnMetadata[] = [
      { id: "count", columnType: "NON_NEGATIVE_INT", label: "Count" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["count", { operator: "between", value: [[0, 100]] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ count: { between: [0, 100] } });
  });

  it("H3: DATETIME between two ISO strings produces { between: [min, max] }", () => {
    const columns: ColumnMetadata[] = [
      { id: "createdAt", columnType: "DATETIME", label: "Created At" },
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "createdAt",
        {
          operator: "between",
          value: [["2024-01-01T00:00:00.000Z", "2024-12-31T23:59:59.000Z"]],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      createdAt: {
        between: ["2024-01-01T00:00:00.000Z", "2024-12-31T23:59:59.000Z"],
      },
    });
  });

  it("H3: between with only min [2, null] produces 2-element array { between: [2, null] } (regression: open-ended range must not collapse to 1-element [2])", () => {
    const columns: ColumnMetadata[] = [
      { id: "score", columnType: "DECIMAL", label: "Score" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["score", { operator: "between", value: [[2, null]] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ score: { between: [2, null] } });
  });

  it("H3: between with only max [null, 5] produces 2-element array { between: [null, 5] }", () => {
    const columns: ColumnMetadata[] = [
      { id: "score", columnType: "DECIMAL", label: "Score" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["score", { operator: "between", value: [[null, 5]] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ score: { between: [null, 5] } });
  });

  it("H3: STRING_ARRAY like filter produces { tags: { like: ['a', 'b'] } }", () => {
    const columns: ColumnMetadata[] = [
      { id: "tags", columnType: "STRING_ARRAY", label: "Tags" },
    ];
    const filters = new Map<string, IFilterValue>([
      ["tags", { operator: "like", value: ["a", "b"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({ tags: { like: ["a", "b"] } });
  });

  it("SELECT single-key plain string uses equals with name key (mirrors REF)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "contactPoint",
        columnType: "SELECT",
        label: "Contact Point",
        refTableId: "Persons",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["contactPoint", { operator: "equals", value: ["Alice"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      contactPoint: { equals: [{ name: "Alice" }] },
    });
  });

  it("MULTISELECT single-key plain string uses equals with name key (mirrors REF_ARRAY)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "tags",
        columnType: "MULTISELECT",
        label: "Tags",
        refTableId: "Tag",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["tags", { operator: "equals", value: ["human", "mouse"] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      tags: { equals: [{ name: "human" }, { name: "mouse" }] },
    });
  });

  it("SELECT composite key objects use _or (mirrors REF composite)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "contactPoint",
        columnType: "SELECT",
        label: "Contact Point",
        refTableId: "Persons",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "contactPoint",
        {
          operator: "equals",
          value: [
            { id: "A", code: "1" },
            { id: "B", code: "2" },
          ],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      contactPoint: {
        _or: [
          { id: { equals: "A" }, code: { equals: "1" } },
          { id: { equals: "B" }, code: { equals: "2" } },
        ],
      },
    });
  });

  it("SELECT single-key non-name pk objects use equals with key objects (bug fix: non-name pk)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "selectType",
        columnType: "SELECT",
        label: "Select Type",
        refTableId: "Options",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      [
        "selectType",
        {
          operator: "equals",
          value: [{ optionKey: "CY" }, { optionKey: "FR" }],
        },
      ],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      selectType: { equals: [{ optionKey: "CY" }, { optionKey: "FR" }] },
    });
  });

  it("MULTISELECT single-key non-name pk objects use equals with key objects (bug fix)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "tags",
        columnType: "MULTISELECT",
        label: "Tags",
        refTableId: "Options",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["tags", { operator: "equals", value: [{ optionKey: "A" }] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      tags: { equals: [{ optionKey: "A" }] },
    });
  });

  it("RADIO single-key non-name pk objects use _or (existing object branch)", () => {
    const columns: ColumnMetadata[] = [
      makeColumn({
        id: "radioType",
        columnType: "RADIO",
        label: "Radio Type",
        refTableId: "Options",
      }),
    ];
    const filters = new Map<string, IFilterValue>([
      ["radioType", { operator: "equals", value: [{ optionKey: "FR" }] }],
    ]);
    const result = buildGraphQLFilter(filters, columns, "");
    expect(result).toEqual({
      radioType: { _or: [{ optionKey: { equals: "FR" } }] },
    });
  });
});

describe("buildGraphQLFilter for enum columns", () => {
  it.each(["ENUM", "ENUM_ARRAY"] as const)(
    "sends the picked %s values as equals, which the backend reads as any of",
    (columnType) => {
      const column = makeColumn({ id: "status", columnType, label: "Status" });
      const filters = new Map<string, IFilterValue>([
        ["status", { operator: "equals", value: ["open", "closed"] }],
      ]);
      expect(buildGraphQLFilter(filters, [column])).toEqual({
        status: { equals: ["open", "closed"] },
      });
    }
  );
});
