import { describe, it, expect, vi } from "vitest";
import { fetchCounts } from "../../../app/utils/fetchCounts";
import { getPrimaryKey } from "../../../app/utils/getPrimaryKey";

vi.mock("../../../app/composables/fetchTableData", () => ({
  getColumnIds: vi.fn(),
}));

vi.mock("../../../app/utils/getPrimaryKey", () => ({
  getPrimaryKey: vi.fn(async (row: Record<string, unknown>) => row),
}));

function makeFetcher(rows: any[], tableId: string) {
  return vi.fn().mockResolvedValue({ [`${tableId}_groupBy`]: rows });
}

describe("fetchCounts - RADIO with key field expansion", () => {
  it("expands single key field in _groupBy query", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name");

    const rows = [
      { count: 7, status: { name: "active" } },
      { count: 1, status: { name: "inactive" } },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Patient",
      "status",
      "RADIO",
      {},
      fetcher,
      "StatusTable",
      null
    );

    const query: string = fetcher.mock.calls[0][1];
    expect(query).toContain("status { name }");
    expect(getPrimaryKey).toHaveBeenCalledWith(
      rows[0]!.status,
      "StatusTable",
      "s"
    );
    expect(result.options).toEqual([
      { name: "active", keyObject: { name: "active" }, count: 7 },
      {
        name: "inactive",
        keyObject: { name: "inactive" },
        count: 1,
      },
    ]);
  });

  it("expands composite key fields", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" id code");

    const rows = [
      { count: 5, status: { id: "A", code: "1" } },
      { count: 3, status: { id: "B", code: "2" } },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Patient",
      "status",
      "RADIO",
      {},
      fetcher,
      "StatusTable",
      null
    );

    expect(result.options).toEqual([
      { name: "A, 1", keyObject: { id: "A", code: "1" }, count: 5 },
      { name: "B, 2", keyObject: { id: "B", code: "2" }, count: 3 },
    ]);
  });

  it("falls back to scalar when no refTableId", async () => {
    const rows = [
      { count: 7, status: "active" },
      { count: 1, status: "inactive" },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Patient",
      "status",
      "RADIO",
      {},
      fetcher
    );

    expect(result.options).toEqual([
      { name: "active", count: 7 },
      { name: "inactive", count: 1 },
    ]);
    expect(result.options[0]).not.toHaveProperty("keyObject");
  });

  it("filters out null responses", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" id");

    const rows = [
      { count: 5, status: { id: "A" } },
      { count: 2, status: null },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Patient",
      "status",
      "RADIO",
      {},
      fetcher,
      "StatusTable",
      null
    );

    expect(result.options).toHaveLength(1);
    expect(result.options[0].name).toBe("A");
  });
});

describe("fetchCounts - nested dotted paths (RADIO)", () => {
  it("returns flat options from nested path", async () => {
    const rows = [
      { count: 7, self: { status: "active" } },
      { count: 1, self: { status: "inactive" } },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "self.status",
      "RADIO",
      {},
      fetcher
    );
    const query: string = fetcher.mock.calls[0][1];
    expect(query).toContain("self { status }");
    expect(result.options).toEqual([
      { name: "active", count: 7 },
      { name: "inactive", count: 1 },
    ]);
  });
});

describe("fetchCounts - limit and saturation", () => {
  it("does NOT include limit: in _groupBy query (backend rejects unknown arg)", async () => {
    const fetcher = makeFetcher([], "Patient");
    await fetchCounts("s", "Patient", "status", "RADIO", {}, fetcher);
    const query: string = fetcher.mock.calls[0][1];
    expect(query).not.toContain("limit:");
  });

  it("does NOT include limit: in _groupBy query with cross-filter", async () => {
    const fetcher = makeFetcher([], "Patient");
    await fetchCounts(
      "s",
      "Patient",
      "status",
      "RADIO",
      { age: { _between: [10, 50] } },
      fetcher
    );
    const query: string = fetcher.mock.calls[0][1];
    expect(query).not.toContain("limit:");
  });

  it("saturated is false when response has fewer than 500 rows", async () => {
    const rows = Array.from({ length: 10 }, (_, i) => ({
      count: 1,
      status: `val${i}`,
    }));
    const fetcher = makeFetcher(rows, "Patient");
    const result = await fetchCounts(
      "s",
      "Patient",
      "status",
      "RADIO",
      {},
      fetcher
    );
    expect(result.saturated).toBe(false);
  });

  it("saturated is true when response has 500 or more rows (post-hoc check)", async () => {
    const rows = Array.from({ length: 500 }, (_, i) => ({
      count: 1,
      status: `val${i}`,
    }));
    const fetcher = makeFetcher(rows, "Patient");
    const result = await fetchCounts(
      "s",
      "Patient",
      "status",
      "RADIO",
      {},
      fetcher
    );
    expect(result.saturated).toBe(true);
  });
});

describe("fetchCounts - REF / REF_ARRAY / REFBACK / SELECT / MULTISELECT via fetchFlatGroupBy strategy", () => {
  it("REF column uses RADIO/CHECKBOX shape: Resources_groupBy { count, <col> { key } }", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name");

    const rows = [
      { count: 5, category: { name: "Cohort study" } },
      { count: 3, category: { name: "Registry" } },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Patient",
      "category",
      "REF",
      {},
      fetcher,
      "CategoryTable",
      null
    );

    expect(result.options).toEqual([
      {
        name: "Cohort study",
        keyObject: { name: "Cohort study" },
        count: 5,
      },
      {
        name: "Registry",
        keyObject: { name: "Registry" },
        count: 3,
      },
    ]);
    expect(fetcher).toHaveBeenCalled();
    const query: string = fetcher.mock.calls[0][1];
    expect(query).toContain("Patient_groupBy");
    expect(query).toContain("category { name }");
    expect(query).not.toContain("category_groupBy");
  });

  it("REF column with composite key sets keyObject on each CountedOption", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" id code");

    const rows = [
      { count: 7, category: { id: "A", code: "1" } },
      { count: 2, category: { id: "B", code: "2" } },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Patient",
      "category",
      "REF",
      {},
      fetcher,
      "CategoryTable",
      null
    );

    expect(result.options).toEqual([
      { name: "A, 1", keyObject: { id: "A", code: "1" }, count: 7 },
      { name: "B, 2", keyObject: { id: "B", code: "2" }, count: 2 },
    ]);
  });

  it("REF_ARRAY column uses fetchFlatGroupBy (same shape as REF)", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name");

    const rows = [{ count: 4, tag: { name: "human" } }];
    const fetcher = vi.fn().mockResolvedValue({ Sample_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Sample",
      "tag",
      "REF_ARRAY",
      {},
      fetcher,
      "TagTable",
      null
    );

    expect(result.options).toHaveLength(1);
    expect(result.options[0]).toMatchObject({
      name: "human",
      keyObject: { name: "human" },
      count: 4,
    });
    expect(fetcher).toHaveBeenCalled();
    const query: string = fetcher.mock.calls[0][1];
    expect(query).toContain("Sample_groupBy");
    expect(query).toContain("tag { name }");
    expect(query).not.toContain("tag_groupBy");
  });

  it("REFBACK column uses fetchFlatGroupBy (same shape as REF)", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name");

    const rows = [{ count: 6, events: { name: "eventA" } }];
    const fetcher = vi.fn().mockResolvedValue({ Resource_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Resource",
      "events",
      "REFBACK",
      {},
      fetcher,
      "EventTable",
      null
    );

    expect(result.options).toHaveLength(1);
    expect(result.options[0]).toMatchObject({
      name: "eventA",
      keyObject: { name: "eventA" },
      count: 6,
    });
    expect(fetcher).toHaveBeenCalled();
    const query: string = fetcher.mock.calls[0][1];
    expect(query).toContain("Resource_groupBy");
    expect(query).toContain("events { name }");
    expect(query).not.toContain("events_groupBy");
  });

  it("SELECT column uses same shape as REF", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name");

    const rows = [
      { count: 5, contactPoint: { name: "Alice" } },
      { count: 3, contactPoint: { name: "Bob" } },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Resources_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Resources",
      "contactPoint",
      "SELECT",
      {},
      fetcher,
      "Persons",
      null
    );

    expect(result.options).toEqual([
      {
        name: "Alice",
        keyObject: { name: "Alice" },
        count: 5,
      },
      {
        name: "Bob",
        keyObject: { name: "Bob" },
        count: 3,
      },
    ]);
    const query: string = fetcher.mock.calls[0][1];
    expect(query).toContain("Resources_groupBy");
    expect(query).toContain("contactPoint { name }");
    expect(query).not.toContain("contactPoint_groupBy");
  });

  it("MULTISELECT column uses same shape as REF_ARRAY", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name");

    const rows = [
      { count: 4, tags: { name: "human" } },
      { count: 2, tags: { name: "mouse" } },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Sample_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Sample",
      "tags",
      "MULTISELECT",
      {},
      fetcher,
      "TagTable",
      null
    );

    expect(result.options).toHaveLength(2);
    expect(result.options[0]).toMatchObject({
      name: "human",
      keyObject: { name: "human" },
      count: 4,
    });
    const query: string = fetcher.mock.calls[0][1];
    expect(query).toContain("Sample_groupBy");
    expect(query).toContain("tags { name }");
    expect(query).not.toContain("tags_groupBy");
  });

  it("REF saturation: >=500 rows sets saturated: true", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name");

    const rows = Array.from({ length: 500 }, (_, idx) => ({
      count: 1,
      category: { name: `val${idx}` },
    }));
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Patient",
      "category",
      "REF",
      {},
      fetcher,
      "CategoryTable",
      null
    );

    expect(result.saturated).toBe(true);
  });

  it("SELECT saturation: >=500 rows sets saturated: true", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name");

    const rows = Array.from({ length: 500 }, (_, idx) => ({
      count: 1,
      contactPoint: { name: `person${idx}` },
    }));
    const fetcher = vi.fn().mockResolvedValue({ Resources_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Resources",
      "contactPoint",
      "SELECT",
      {},
      fetcher,
      "Persons",
      null
    );

    expect(result.saturated).toBe(true);
  });

  it("REF uses refLabelDefault template for option labels when provided", async () => {
    const { getColumnIds } = await import(
      "../../../app/composables/fetchTableData"
    );
    vi.mocked(getColumnIds).mockResolvedValue(" name code");

    const rows = [{ count: 3, category: { name: "Cohort", code: "COH" } }];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "s",
      "Patient",
      "category",
      "REF",
      {},
      fetcher,
      "CategoryTable",
      null,
      "${name} (${code})"
    );

    expect(result.options).toHaveLength(1);
    expect(result.options[0].name).toBe("Cohort (COH)");
  });
});

describe("fetchCounts - BOOL and BOOL_ARRAY via three aliased _agg counts", () => {
  const counts = { yes: { count: 4 }, no: { count: 2 }, empty: { count: 7 } };

  it.each(["BOOL", "BOOL_ARRAY"])(
    "%s sends one request with a yes, no and empty alias under the other filters",
    async (columnType) => {
      const fetcher = vi.fn().mockResolvedValue(counts);
      const result = await fetchCounts(
        "s",
        "Types",
        "flag",
        columnType,
        { name: { like: ["a", "b"] } },
        fetcher
      );
      expect(fetcher).toHaveBeenCalledTimes(1);
      expect(fetcher.mock.calls[0]![1]).toBe(
        `{
    yes: Types_agg(filter: {name: {like: ["a", "b"]}, flag: {equals: [true]}}) { count }
    no: Types_agg(filter: {name: {like: ["a", "b"]}, flag: {equals: [false]}}) { count }
    empty: Types_agg(filter: {name: {like: ["a", "b"]}, flag: {is_null: true}}) { count }
  }`
      );
      expect(result.saturated).toBe(false);
      expect(result.options).toEqual([
        { name: "true", label: "Yes", count: 4 },
        { name: "false", label: "No", count: 2 },
        { name: "_null_", label: "Not set", count: 7 },
      ]);
    }
  );

  it("puts the three filters under a nested path without touching the cross filter", async () => {
    const fetcher = vi.fn().mockResolvedValue(counts);
    const crossFilter = { order: { status: { equals: ["open"] } } };
    await fetchCounts("s", "Types", "order.flag", "BOOL", crossFilter, fetcher);
    expect(fetcher.mock.calls[0]![1]).toContain(
      'yes: Types_agg(filter: {order: {status: {equals: ["open"]}, flag: {equals: [true]}}})'
    );
    expect(crossFilter).toEqual({ order: { status: { equals: ["open"] } } });
  });

  it("counts a missing alias as 0", async () => {
    const fetcher = vi.fn().mockResolvedValue({ yes: { count: 1 } });
    const result = await fetchCounts("s", "Types", "flag", "BOOL", {}, fetcher);
    expect(result.options.map((option) => option.count)).toEqual([1, 0, 0]);
  });
});
