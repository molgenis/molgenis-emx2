import { describe, it, expect } from "vitest";
import {
  serializeFilterValue,
  parseFilterValue,
  serializeFiltersToUrl,
  parseFiltersFromUrl,
} from "../../../app/utils/filterUrlParams";
import { buildGraphQLFilter } from "../../../app/utils/buildGqlFilter";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { IFilterValue } from "../../../types/filters";

describe("serializeFilterValue", () => {
  it.each([
    [["John"], "John"],
    [["dog", "cat"], "dog|cat"],
    [["cat dog", "bird"], "cat dog|bird"],
  ])("serializes like %j as %s", (terms, expected) => {
    expect(serializeFilterValue({ operator: "like", value: terms })).toBe(
      expected
    );
  });

  it.each([
    [[[10, 20]], "10..20"],
    [[[10, null]], "10.."],
    [[[null, 20]], "..20"],
    [
      [
        [10, 20],
        [30, 40],
      ],
      "10..20|30..40",
    ],
    [
      [
        [null, null],
        [30, 40],
      ],
      "30..40",
    ],
    [[[null, null]], null],
    [[], null],
    [[["2024-01-01", "2024-12-31"]], "2024-01-01..2024-12-31"],
  ] as const)("serializes between %j as %s", (ranges, expected) => {
    expect(
      serializeFilterValue({
        operator: "between",
        value: ranges.map((r) => [...r]) as any,
      })
    ).toBe(expected);
  });

  it("serializes equals operator with simple values using pipe", () => {
    const result = serializeFilterValue({
      operator: "equals",
      value: ["a", "b", "c"],
    });
    expect(result).toBe("a|b|c");
  });

  it("serializes equals operator with ref objects as pipe-separated keys", () => {
    const result = serializeFilterValue({
      operator: "equals",
      value: [{ name: "Cat1" }, { name: "Cat2" }],
    });
    expect(result).toBe("Cat1|Cat2");
  });

  it("serializes notNull operator", () => {
    const result = serializeFilterValue({ operator: "notNull", value: true });
    expect(result).toBe("!null");
  });

  it("serializes isNull operator", () => {
    const result = serializeFilterValue({ operator: "isNull", value: true });
    expect(result).toBe("null");
  });
});

describe("parseFilterValue", () => {
  const stringColumn: IColumn = { id: "name", columnType: "STRING" };
  const intColumn: IColumn = { id: "age", columnType: "INT" };
  const dateColumn: IColumn = { id: "birth", columnType: "DATE" };
  const refColumn: IColumn = { id: "category", columnType: "REF" };
  const uuidColumn: IColumn = { id: "id", columnType: "UUID" };

  it("parses simple string as a like list of one", () => {
    const result = parseFilterValue("John", stringColumn);
    expect(result).toEqual({ operator: "like", value: ["John"] });
  });

  it.each([
    "STRING",
    "STRING_ARRAY",
    "TEXT",
    "EMAIL",
    "HYPERLINK",
    "AUTO_ID",
    "TEXT_ARRAY",
    "EMAIL_ARRAY",
    "HYPERLINK_ARRAY",
  ] as const)(
    "splits pipe separated %s values into a like list",
    (columnType) => {
      const column: IColumn = { id: "c", columnType };
      expect(parseFilterValue("dog|cat", column)).toEqual({
        operator: "like",
        value: ["dog", "cat"],
      });
    }
  );

  it.each(["BOOL_ARRAY"] as const)(
    "reads %s as an equals list, one value or many",
    (columnType) => {
      const column: IColumn = { id: "c", columnType };
      expect(parseFilterValue("a", column)).toEqual({
        operator: "equals",
        value: ["a"],
      });
      expect(parseFilterValue("a|b", column)).toEqual({
        operator: "equals",
        value: ["a", "b"],
      });
    }
  );

  it.each([
    [
      "10..20|30..40",
      [
        [10, 20],
        [30, 40],
      ],
    ],
    [
      "10..|..5",
      [
        [10, null],
        [null, 5],
      ],
    ],
    [
      "10..20|25",
      [
        [10, 20],
        [25, 25],
      ],
    ],
  ])("parses int ranges %s", (urlValue, expected) => {
    expect(parseFilterValue(urlValue, intColumn)).toEqual({
      operator: "between",
      value: expected,
    });
  });

  it("parses several date ranges", () => {
    expect(
      parseFilterValue("2024-01-01..2024-02-01|2025-01-01..", dateColumn)
    ).toEqual({
      operator: "between",
      value: [
        ["2024-01-01", "2024-02-01"],
        ["2025-01-01", null],
      ],
    });
  });

  it("parses range for int", () => {
    const result = parseFilterValue("10..20", intColumn);
    expect(result).toEqual({ operator: "between", value: [[10, 20]] });
  });

  it("parses range with only min for int", () => {
    const result = parseFilterValue("10..", intColumn);
    expect(result).toEqual({ operator: "between", value: [[10, null]] });
  });

  it("parses range with only max for int", () => {
    const result = parseFilterValue("..20", intColumn);
    expect(result).toEqual({ operator: "between", value: [[null, 20]] });
  });

  it("parses single int as equals", () => {
    const result = parseFilterValue("25", intColumn);
    expect(result).toEqual({ operator: "equals", value: 25 });
  });

  it("parses date range", () => {
    const result = parseFilterValue("2024-01-01..2024-12-31", dateColumn);
    expect(result).toEqual({
      operator: "between",
      value: [["2024-01-01", "2024-12-31"]],
    });
  });

  it("parses pipe-separated ref values as objects", () => {
    const result = parseFilterValue("Cat1|Cat2", refColumn);
    expect(result).toEqual({
      operator: "equals",
      value: [{ name: "Cat1" }, { name: "Cat2" }],
    });
  });

  it("parses simple ref value as array", () => {
    const result = parseFilterValue("Cat1", refColumn);
    expect(result).toEqual({ operator: "equals", value: [{ name: "Cat1" }] });
  });

  it("parses ref value with custom field as array", () => {
    const result = parseFilterValue("123", refColumn, "id");
    expect(result).toEqual({ operator: "equals", value: [{ id: "123" }] });
  });

  it("parses pipe-separated ref values with custom field", () => {
    const result = parseFilterValue("123|456", refColumn, "id");
    expect(result).toEqual({
      operator: "equals",
      value: [{ id: "123" }, { id: "456" }],
    });
  });

  it("parses null", () => {
    const result = parseFilterValue("null", stringColumn);
    expect(result).toEqual({ operator: "isNull", value: true });
  });

  it("parses !null", () => {
    const result = parseFilterValue("!null", stringColumn);
    expect(result).toEqual({ operator: "notNull", value: true });
  });

  it("returns null for empty value", () => {
    const result = parseFilterValue("", stringColumn);
    expect(result).toBeNull();
  });

  it("parses UUID filter as equals", () => {
    const result = parseFilterValue(
      "550e8400-e29b-41d4-a716-446655440000",
      uuidColumn
    );
    expect(result).toEqual({
      operator: "equals",
      value: "550e8400-e29b-41d4-a716-446655440000",
    });
  });

  it("parses ontology value as plain string array (not object array)", () => {
    const ontologyColumn: IColumn = { id: "tags", columnType: "ONTOLOGY" };
    const result = parseFilterValue("Adult", ontologyColumn);
    expect(result).toEqual({ operator: "equals", value: ["Adult"] });
  });

  it("parses pipe-separated ontology values as plain string array", () => {
    const ontologyColumn: IColumn = { id: "tags", columnType: "ONTOLOGY" };
    const result = parseFilterValue("Adult|Child", ontologyColumn);
    expect(result).toEqual({ operator: "equals", value: ["Adult", "Child"] });
  });

  it("parses ONTOLOGY_ARRAY value as plain string array", () => {
    const ontologyArrayColumn: IColumn = {
      id: "tags",
      columnType: "ONTOLOGY_ARRAY",
    };
    const result = parseFilterValue("Adult|Child", ontologyArrayColumn);
    expect(result).toEqual({ operator: "equals", value: ["Adult", "Child"] });
  });
});

describe("serializeFiltersToUrl", () => {
  const columns: IColumn[] = [
    { id: "name", columnType: "STRING" },
    { id: "age", columnType: "INT" },
    { id: "category", columnType: "REF" },
  ];

  it("returns empty object for empty state", () => {
    const result = serializeFiltersToUrl(new Map(), "", columns);
    expect(result).toEqual({});
  });

  it("serializes search with the search key", () => {
    const result = serializeFiltersToUrl(new Map(), "test search", columns);
    expect(result).toEqual({ search: "test search" });
  });

  it("serializes filters", () => {
    const filters = new Map<string, IFilterValue>([
      ["name", { operator: "like", value: ["John"] }],
      ["age", { operator: "between", value: [[18, 65]] }],
    ]);
    const result = serializeFiltersToUrl(filters, "", columns);
    expect(result).toEqual({ name: "John", age: "18..65" });
  });

  it("serializes both search and filters", () => {
    const filters = new Map<string, IFilterValue>([
      ["name", { operator: "like", value: ["John"] }],
    ]);
    const result = serializeFiltersToUrl(filters, "test", columns);
    expect(result).toEqual({ search: "test", name: "John" });
  });

  it("marks a filter on a column named like a table setting", () => {
    const filters = new Map<string, IFilterValue>([
      ["search", { operator: "like", value: ["intro"] }],
      ["page", { operator: "between", value: [[1, 5]] }],
    ]);
    const result = serializeFiltersToUrl(filters, "test", [
      { id: "search", columnType: "STRING" },
      { id: "page", columnType: "INT" },
    ]);
    expect(result).toEqual({
      search: "test",
      "search~filter": "intro",
      "page~filter": "1..5",
    });
  });

  it("skips unknown columns", () => {
    const filters = new Map<string, IFilterValue>([
      ["unknown", { operator: "like", value: ["test"] }],
    ]);
    const result = serializeFiltersToUrl(filters, "", columns);
    expect(result).toEqual({});
  });

  it("serializes ref filters with dotted key syntax", () => {
    const filters = new Map<string, IFilterValue>([
      [
        "category",
        { operator: "equals", value: [{ name: "Cat1" }, { name: "Cat2" }] },
      ],
    ]);
    const result = serializeFiltersToUrl(filters, "", columns);
    expect(result).toEqual({ "category.name": "Cat1|Cat2" });
  });

  it("serializes ref filters with non-name field", () => {
    const filters = new Map<string, IFilterValue>([
      ["category", { operator: "equals", value: { id: "123" } }],
    ]);
    const result = serializeFiltersToUrl(filters, "", columns);
    expect(result).toEqual({ "category.id": "123" });
  });

  it("serializes 3-level nested ref filter to URL", () => {
    const columns = [
      { id: "order", columnType: "REF", label: "Order", refTableId: "Order" },
    ];
    const filters = new Map();
    filters.set("order.pet.category", {
      operator: "equals",
      value: { name: "dogs" },
    });
    const result = serializeFiltersToUrl(filters, "", columns);
    expect(result["order.pet.category.name"]).toBe("dogs");
  });

  it("serializes nested ontology filter (plain string values) with .name suffix", () => {
    const columns = [
      {
        id: "collectionEvents",
        columnType: "REF_ARRAY",
        label: "Collection Events",
        refTableId: "CollectionEvent",
      },
    ];
    const filters = new Map();
    filters.set("collectionEvents.ageGroups", {
      operator: "equals",
      value: ["Adult", "Child"],
    });
    const result = serializeFiltersToUrl(filters, "", columns);
    expect(result["collectionEvents.ageGroups.name"]).toBe("Adult|Child");
  });
});

describe("parseFiltersFromUrl", () => {
  const columns: IColumn[] = [
    { id: "name", columnType: "STRING" },
    { id: "age", columnType: "INT" },
    { id: "category", columnType: "REF" },
  ];

  it("returns empty state for empty query", () => {
    const result = parseFiltersFromUrl({}, columns);
    expect(result.filters.size).toBe(0);
    expect(result.search).toBe("");
  });

  it("parses search from the search param", () => {
    const result = parseFiltersFromUrl({ search: "test" }, columns);
    expect(result.search).toBe("test");
    expect(result.filters.size).toBe(0);
  });

  it("parses filters", () => {
    const result = parseFiltersFromUrl(
      { name: "John", age: "18..65" },
      columns
    );
    expect(result.filters.size).toBe(2);
    expect(result.filters.get("name")).toEqual({
      operator: "like",
      value: ["John"],
    });
    expect(result.filters.get("age")).toEqual({
      operator: "between",
      value: [[18, 65]],
    });
  });

  it("skips reserved params (mg_*)", () => {
    const result = parseFiltersFromUrl(
      { search: "test", mg_page: "2", mg_limit: "10" },
      columns
    );
    expect(result.search).toBe("test");
    expect(result.filters.size).toBe(0);
  });

  it("parses a marked filter on a column named like a table setting", () => {
    const result = parseFiltersFromUrl(
      { columns: "name,age", "columns~filter": "intro", "page~filter": "1..5" },
      [
        { id: "columns", columnType: "STRING" },
        { id: "page", columnType: "INT" },
      ]
    );
    expect(result.filters.size).toBe(2);
    expect(result.filters.get("columns")).toEqual({
      operator: "like",
      value: ["intro"],
    });
    expect(result.filters.get("page")).toEqual({
      operator: "between",
      value: [[1, 5]],
    });
  });

  it("skips table settings, also when a column has the same id", () => {
    const result = parseFiltersFromUrl(
      { sort: "-name", page: "2", pagesize: "50", columns: "name,age" },
      [
        ...columns,
        { id: "columns", columnType: "STRING" },
        { id: "page", columnType: "INT" },
      ]
    );
    expect(result.filters.size).toBe(0);
  });

  it("skips unknown columns", () => {
    const result = parseFiltersFromUrl({ unknown: "value" }, columns);
    expect(result.filters.size).toBe(0);
  });

  it("parses ref filters with dotted key syntax", () => {
    const result = parseFiltersFromUrl(
      { "category.name": "Cat1|Cat2" },
      columns
    );
    expect(result.filters.get("category")).toEqual({
      operator: "equals",
      value: [{ name: "Cat1" }, { name: "Cat2" }],
    });
  });

  it("parses ref filters with non-name field", () => {
    const result = parseFiltersFromUrl({ "category.id": "123" }, columns);
    expect(result.filters.get("category")).toEqual({
      operator: "equals",
      value: [{ id: "123" }],
    });
  });

  it("parses ref filters with backward compatibility (no dot)", () => {
    const result = parseFiltersFromUrl({ category: "Cat1|Cat2" }, columns);
    expect(result.filters.get("category")).toEqual({
      operator: "equals",
      value: [{ name: "Cat1" }, { name: "Cat2" }],
    });
  });

  it("parses 3-level nested ref filter from URL", () => {
    const columns = [
      { id: "order", columnType: "REF", label: "Order", refTableId: "Order" },
    ];
    const result = parseFiltersFromUrl(
      { "order.pet.category.name": "dogs" },
      columns
    );
    expect(result.filters.get("order.pet.category")).toEqual({
      operator: "equals",
      value: [{ name: "dogs" }],
    });
  });
});

describe("extractStringKey (via serializeFilterValue)", () => {
  it("extracts nested string value", () => {
    const result = serializeFilterValue({
      operator: "equals",
      value: { data: { name: "NestedValue" } },
    });
    expect(result).toBe("NestedValue");
  });

  it("handles empty objects gracefully", () => {
    const result = serializeFilterValue({
      operator: "equals",
      value: {},
    });
    expect(result).toBe("");
  });

  it("handles deeply nested objects with recursion limit", () => {
    const deepObj = {
      a: {
        b: {
          c: {
            d: {
              e: { f: { g: { h: { i: { j: { k: { l: "tooDeep" } } } } } } },
            },
          },
        },
      },
    };
    const result = serializeFilterValue({
      operator: "equals",
      value: deepObj,
    });
    expect(result).toBe("[object Object]");
  });
});

describe("REF filter URL round-trip", () => {
  const refColumn: IColumn = { id: "type", columnType: "REF" };
  const columns: IColumn[] = [refColumn];

  it("single REF value: URL → parse → serialize → same URL", () => {
    const query = { "type.name": "Cohort study" };
    const { filters } = parseFiltersFromUrl(query, columns);
    const serialized = serializeFiltersToUrl(filters, "", columns);
    expect(serialized).toEqual({ "type.name": "Cohort study" });
  });

  it("multiple REF values: URL → parse → serialize → same URL", () => {
    const query = { "type.name": "Cohort study|Registry" };
    const { filters } = parseFiltersFromUrl(query, columns);
    const serialized = serializeFiltersToUrl(filters, "", columns);
    expect(serialized).toEqual({ "type.name": "Cohort study|Registry" });
  });

  it("REF filter produces correct GraphQL filter", () => {
    const query = { "type.name": "Cohort study" };
    const { filters } = parseFiltersFromUrl(query, columns);
    const gql = buildGraphQLFilter(filters, columns);
    expect(gql).toEqual({ type: { name: { equals: ["Cohort study"] } } });
  });

  it("multiple REF values produce correct GraphQL filter", () => {
    const query = { "type.name": "Cohort study|Registry" };
    const { filters } = parseFiltersFromUrl(query, columns);
    const gql = buildGraphQLFilter(filters, columns);
    expect(gql).toEqual({
      type: { name: { equals: ["Cohort study", "Registry"] } },
    });
  });
});

describe("BOOL/RADIO/CHECKBOX URL round-trip", () => {
  const boolColumn: IColumn = {
    id: "mainCatalogue",
    columnType: "BOOL",
    label: "Main catalogue",
  };
  const radioColumn: IColumn = {
    id: "gender",
    columnType: "RADIO",
    label: "Gender",
  };
  const checkboxColumn: IColumn = {
    id: "options",
    columnType: "CHECKBOX",
    label: "Options",
  };

  it("BOOL 'true' parses to {operator: 'equals', value: ['true']}", () => {
    expect(parseFilterValue("true", boolColumn)).toEqual({
      operator: "equals",
      value: ["true"],
    });
  });

  it("BOOL 'false' parses to {operator: 'equals', value: ['false']}", () => {
    expect(parseFilterValue("false", boolColumn)).toEqual({
      operator: "equals",
      value: ["false"],
    });
  });

  it("BOOL '_null_' parses to {operator: 'equals', value: ['_null_']}", () => {
    expect(parseFilterValue("_null_", boolColumn)).toEqual({
      operator: "equals",
      value: ["_null_"],
    });
  });

  it("BOOL 'true|false' parses to {operator: 'equals', value: ['true', 'false']}", () => {
    expect(parseFilterValue("true|false", boolColumn)).toEqual({
      operator: "equals",
      value: ["true", "false"],
    });
  });

  it("BOOL serialize {operator: 'equals', value: ['true']} → 'true'", () => {
    expect(serializeFilterValue({ operator: "equals", value: ["true"] })).toBe(
      "true"
    );
  });

  it("BOOL round-trip: serialize then parse returns same value", () => {
    const columns: IColumn[] = [boolColumn];
    const original: IFilterValue = { operator: "equals", value: ["true"] };
    const serialized = serializeFilterValue(original);
    const { filters } = parseFiltersFromUrl(
      { mainCatalogue: serialized! },
      columns
    );
    expect(filters.get("mainCatalogue")).toEqual(original);
  });

  it("RADIO value parses correctly", () => {
    expect(parseFilterValue("male", radioColumn)).toEqual({
      operator: "equals",
      value: ["male"],
    });
  });

  it("CHECKBOX value parses correctly", () => {
    expect(parseFilterValue("a|b", checkboxColumn)).toEqual({
      operator: "equals",
      value: ["a", "b"],
    });
  });
});

describe("RADIO flat URL serialization", () => {
  it("RADIO serializes with flat key (no .name suffix)", () => {
    const columns = [
      { id: "status", columnType: "RADIO", refTableId: "Status" },
    ] as IColumn[];
    const filters = new Map<string, IFilterValue>();
    filters.set("status", {
      operator: "equals",
      value: ["active", "inactive"],
    });

    const params = serializeFiltersToUrl(filters, "", columns);
    expect(params).toHaveProperty("status", "active|inactive");
    expect(params).not.toHaveProperty("status.name");
  });

  it("RADIO roundtrips through URL with plain strings", () => {
    const columns = [
      { id: "status", columnType: "RADIO", refTableId: "Status" },
    ] as IColumn[];
    const original = new Map<string, IFilterValue>();
    original.set("status", { operator: "equals", value: ["active"] });

    const params = serializeFiltersToUrl(original, "", columns);
    const { filters } = parseFiltersFromUrl(params, columns);
    expect(filters.get("status")).toEqual(original.get("status"));
  });

  it("RADIO with non-name pk key objects serializes with dotted key", () => {
    const columns = [
      { id: "radioType", columnType: "RADIO", refTableId: "Options" },
    ] as IColumn[];
    const filters = new Map<string, IFilterValue>();
    filters.set("radioType", {
      operator: "equals",
      value: [{ optionKey: "FR" }],
    });

    const params = serializeFiltersToUrl(filters, "", columns);
    expect(params).toHaveProperty("radioType.optionKey", "FR");
    expect(params).not.toHaveProperty("radioType");
  });

  it("RADIO with non-name pk key objects roundtrips through URL", () => {
    const columns = [
      { id: "radioType", columnType: "RADIO", refTableId: "Options" },
    ] as IColumn[];
    const original = new Map<string, IFilterValue>();
    original.set("radioType", {
      operator: "equals",
      value: [{ optionKey: "FR" }, { optionKey: "CY" }],
    });

    const params = serializeFiltersToUrl(original, "", columns);
    const { filters } = parseFiltersFromUrl(params, columns);
    expect(filters.get("radioType")).toEqual(original.get("radioType"));
  });

  it("CHECKBOX with non-name pk key objects serializes with dotted key", () => {
    const columns = [
      { id: "options", columnType: "CHECKBOX", refTableId: "Options" },
    ] as IColumn[];
    const filters = new Map<string, IFilterValue>();
    filters.set("options", {
      operator: "equals",
      value: [{ optionKey: "A" }, { optionKey: "B" }],
    });

    const params = serializeFiltersToUrl(filters, "", columns);
    expect(params).toHaveProperty("options.optionKey", "A|B");
    expect(params).not.toHaveProperty("options");
  });
});

describe("REF flat URL serialization (same path as RADIO/CHECKBOX)", () => {
  it("REF serializes with flat key when value is plain strings (no .name suffix)", () => {
    const columns = [
      { id: "category", columnType: "REF", refTableId: "Category" },
    ] as IColumn[];
    const filters = new Map<string, IFilterValue>();
    filters.set("category", {
      operator: "equals",
      value: ["Cohort study", "Registry"],
    });

    const params = serializeFiltersToUrl(filters, "", columns);
    expect(params).toHaveProperty("category", "Cohort study|Registry");
    expect(params).not.toHaveProperty("category.name");
  });

  it("REF roundtrips flat single-key through URL", () => {
    const columns = [
      { id: "category", columnType: "REF", refTableId: "Category" },
    ] as IColumn[];
    const original = new Map<string, IFilterValue>();
    original.set("category", { operator: "equals", value: ["Cohort study"] });

    const params = serializeFiltersToUrl(original, "", columns);
    const { filters } = parseFiltersFromUrl(params, columns);
    expect(filters.get("category")).toEqual(original.get("category"));
  });

  it("REF_ARRAY serializes flat (same as RADIO)", () => {
    const columns = [
      { id: "tags", columnType: "REF_ARRAY", refTableId: "Tag" },
    ] as IColumn[];
    const filters = new Map<string, IFilterValue>();
    filters.set("tags", { operator: "equals", value: ["human", "mouse"] });

    const params = serializeFiltersToUrl(filters, "", columns);
    expect(params).toHaveProperty("tags", "human|mouse");
    expect(params).not.toHaveProperty("tags.name");
  });

  it("REFBACK serializes flat (same as RADIO)", () => {
    const columns = [
      { id: "events", columnType: "REFBACK", refTableId: "Event" },
    ] as IColumn[];
    const filters = new Map<string, IFilterValue>();
    filters.set("events", { operator: "equals", value: ["eventA"] });

    const params = serializeFiltersToUrl(filters, "", columns);
    expect(params).toHaveProperty("events", "eventA");
    expect(params).not.toHaveProperty("events.name");
  });

  it("SELECT serializes flat (same as REF)", () => {
    const columns = [
      { id: "contactPoint", columnType: "SELECT", refTableId: "Persons" },
    ] as IColumn[];
    const filters = new Map<string, IFilterValue>();
    filters.set("contactPoint", {
      operator: "equals",
      value: ["Alice", "Bob"],
    });

    const params = serializeFiltersToUrl(filters, "", columns);
    expect(params).toHaveProperty("contactPoint", "Alice|Bob");
    expect(params).not.toHaveProperty("contactPoint.name");
  });

  it("SELECT roundtrips flat single-key through URL", () => {
    const columns = [
      { id: "contactPoint", columnType: "SELECT", refTableId: "Persons" },
    ] as IColumn[];
    const original = new Map<string, IFilterValue>();
    original.set("contactPoint", { operator: "equals", value: ["Alice"] });

    const params = serializeFiltersToUrl(original, "", columns);
    const { filters } = parseFiltersFromUrl(params, columns);
    expect(filters.get("contactPoint")).toEqual(original.get("contactPoint"));
  });

  it("MULTISELECT serializes flat (same as REF_ARRAY)", () => {
    const columns = [
      { id: "tags", columnType: "MULTISELECT", refTableId: "Tag" },
    ] as IColumn[];
    const filters = new Map<string, IFilterValue>();
    filters.set("tags", { operator: "equals", value: ["human", "mouse"] });

    const params = serializeFiltersToUrl(filters, "", columns);
    expect(params).toHaveProperty("tags", "human|mouse");
    expect(params).not.toHaveProperty("tags.name");
  });

  it("MULTISELECT roundtrips flat single-key through URL", () => {
    const columns = [
      { id: "tags", columnType: "MULTISELECT", refTableId: "Tag" },
    ] as IColumn[];
    const original = new Map<string, IFilterValue>();
    original.set("tags", { operator: "equals", value: ["human"] });

    const params = serializeFiltersToUrl(original, "", columns);
    const { filters } = parseFiltersFromUrl(params, columns);
    expect(filters.get("tags")).toEqual(original.get("tags"));
  });
});

describe("nested REF like filter URL round-trip", () => {
  const refArrayColumn: IColumn = {
    id: "collectionEvents",
    columnType: "REF_ARRAY",
    refTableId: "CollectionEvent",
    label: "Collection events",
  };
  const columns: IColumn[] = [refArrayColumn];

  it("like filter on nested REF text column round-trips without losing operator", () => {
    const original = new Map<string, IFilterValue>([
      ["collectionEvents.name", { operator: "like", value: ["Smith"] }],
    ]);
    const urlParams = serializeFiltersToUrl(original, "", columns);
    const { filters } = parseFiltersFromUrl(urlParams, columns);
    expect(filters.get("collectionEvents.name")).toEqual({
      operator: "like",
      value: ["Smith"],
    });
  });

  it("like filter on nested REF text column produces correct URL key", () => {
    const original = new Map<string, IFilterValue>([
      ["collectionEvents.name", { operator: "like", value: ["Smith"] }],
    ]);
    const urlParams = serializeFiltersToUrl(original, "", columns);
    expect(Object.keys(urlParams)).toContain("collectionEvents.name~like");
    expect(urlParams["collectionEvents.name~like"]).toBe("Smith");
  });

  it("like filter on nested REF text column does not produce equals operator on parse", () => {
    const original = new Map<string, IFilterValue>([
      ["collectionEvents.name", { operator: "like", value: ["Smith"] }],
    ]);
    const urlParams = serializeFiltersToUrl(original, "", columns);
    const { filters } = parseFiltersFromUrl(urlParams, columns);
    expect(filters.get("collectionEvents.name")?.operator).toBe("like");
  });
});

describe("string filter round-trip (type → URL → parse → buildFilter)", () => {
  const stringColumn: IColumn = {
    id: "name",
    label: "Name",
    columnType: "STRING",
  };
  const columns = [stringColumn];

  it.each([
    [["aap"], "aap"],
    [["aap", "noot"], "aap|noot"],
    [["aap noot", "mies"], "aap noot|mies"],
  ])("terms %j travel as %s", (terms, url) => {
    const filterValue: IFilterValue = { operator: "like", value: terms };
    const serialized = serializeFilterValue(filterValue);
    expect(serialized).toBe(url);
    const parsed = parseFilterValue(serialized!, stringColumn);
    expect(parsed).toEqual(filterValue);
    expect(buildGraphQLFilter(new Map([["name", parsed!]]), columns)).toEqual({
      name: { like: terms },
    });
  });
});

describe("multi-value filters through the whole URL", () => {
  const columns: IColumn[] = [
    { id: "name", columnType: "STRING" },
    { id: "age", columnType: "INT" },
    { id: "tags", columnType: "STRING_ARRAY" },
    { id: "order", columnType: "REF", refTableId: "Order" },
  ];

  it.each([
    [
      "text",
      new Map<string, IFilterValue>([
        ["name", { operator: "like", value: ["dog", "cat"] }],
      ]),
      { name: "dog|cat" },
    ],
    [
      "nested text",
      new Map<string, IFilterValue>([
        ["order.status", { operator: "like", value: ["a", "b"] }],
      ]),
      { "order.status~like": "a|b" },
    ],
    [
      "ranges",
      new Map<string, IFilterValue>([
        [
          "age",
          {
            operator: "between",
            value: [
              [10, 20],
              [30, 40],
            ],
          },
        ],
      ]),
      { age: "10..20|30..40" },
    ],
    [
      "STRING_ARRAY text",
      new Map<string, IFilterValue>([
        ["tags", { operator: "like", value: ["a", "b"] }],
      ]),
      { tags: "a|b" },
    ],
  ])("%s serializes and parses back", (_name, filters, query) => {
    expect(serializeFiltersToUrl(filters, "", columns)).toEqual(query);
    expect(parseFiltersFromUrl(query, columns).filters).toEqual(filters);
  });

  it("a plus in the URL reads as a space inside a phrase", () => {
    expect(
      parseFiltersFromUrl({ name: "cat+dog|bird" }, columns).filters.get("name")
    ).toEqual({ operator: "like", value: ["cat dog", "bird"] });
  });
});

describe("parseFilterValue for enum columns", () => {
  it.each(["ENUM", "ENUM_ARRAY"] as const)(
    "reads a pipe separated %s value back as an equals filter",
    (columnType) => {
      const column: IColumn = { id: "status", label: "Status", columnType };
      expect(parseFilterValue("open|closed", column)).toEqual({
        operator: "equals",
        value: ["open", "closed"],
      });
      expect(parseFilterValue("open", column)).toEqual({
        operator: "equals",
        value: ["open"],
      });
    }
  );
});
