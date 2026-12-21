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

describe("fetchCounts - nested dotted paths (ONTOLOGY)", () => {
  it("builds nested GraphQL and parses nested response for ontology", async () => {
    const rows = [
      {
        count: 4,
        self: {
          ontologySmallType: { name: "typeA", label: "Type A", parent: null },
        },
      },
      {
        count: 2,
        self: {
          ontologySmallType: {
            name: "typeB",
            label: "Type B",
            parent: { name: "typeA" },
          },
        },
      },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });
    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "self.ontologySmallType",
      "ONTOLOGY",
      {},
      fetcher
    );
    expect(fetcher).toHaveBeenCalledOnce();
    const query: string = fetcher.mock.calls[0][1];
    expect(query).toContain("self {");
    expect(query).toContain("ontologySmallType { name label parent { name } }");
    expect(query).not.toContain("self.ontologySmallType");
    expect(result.options).toHaveLength(1);
    expect(result.options[0].name).toBe("typeA");
    expect(result.options[0].children).toHaveLength(1);
    expect(result.options[0].children![0].name).toBe("typeB");
  });
});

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
      { name: "active", keyObject: { name: "active" }, count: 7, overlap: 0 },
      {
        name: "inactive",
        keyObject: { name: "inactive" },
        count: 1,
        overlap: 0,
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
      { name: "A, 1", keyObject: { id: "A", code: "1" }, count: 5, overlap: 0 },
      { name: "B, 2", keyObject: { id: "B", code: "2" }, count: 3, overlap: 0 },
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
      { name: "active", count: 7, overlap: 0 },
      { name: "inactive", count: 1, overlap: 0 },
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
      { name: "active", count: 7, overlap: 0 },
      { name: "inactive", count: 1, overlap: 0 },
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

describe("fetchCounts - hierarchical ontology (refTableId provided)", () => {
  function makeHierarchicalFetcher(
    ancestorTerms: Array<{
      name: string;
      label?: string;
      parent?: { name: string } | null;
    }>,
    groupByRows: Array<{ count: number; [key: string]: any }>,
    aggCountsByParent: Record<string, number>
  ) {
    return vi.fn().mockImplementation((_schemaId: string, query: string) => {
      if (query.includes("_match_any_including_parents")) {
        return Promise.resolve({ OntologyTable: ancestorTerms });
      }
      if (query.includes("_groupBy")) {
        return Promise.resolve({ Patient_groupBy: groupByRows });
      }
      if (query.includes("_agg")) {
        const match = query.match(
          /_match_any_including_children:\s*\["([^"]+)"\]/
        );
        const parentName = match?.[1];
        const count = parentName ? aggCountsByParent[parentName] ?? 0 : 0;
        return Promise.resolve({ Patient_agg: { count } });
      }
      return Promise.resolve({});
    });
  }

  it("uses two queries: _groupBy then _match_any_including_parents", async () => {
    const groupByRows = [
      {
        count: 3,
        disease: { name: "child1", label: "Child 1", parent: { name: "root" } },
      },
    ];
    const ancestorTerms = [
      { name: "root", label: "Root", parent: null },
      { name: "child1", label: "Child 1", parent: { name: "root" } },
    ];
    const fetcher = makeHierarchicalFetcher(ancestorTerms, groupByRows, {});

    await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher,
      "OntologyTable",
      null
    );

    const queries: string[] = fetcher.mock.calls.map(
      ([_s, q]: [string, string]) => q
    );
    expect(queries.some((q) => q.includes("_groupBy"))).toBe(true);
    expect(
      queries.some((q) => q.includes("_match_any_including_parents"))
    ).toBe(true);
    expect(queries.some((q) => q.includes("_agg"))).toBe(false);
  });

  it("fetches only counted terms and their ancestors, applies leaf counts", async () => {
    const groupByRows = [
      {
        count: 3,
        disease: { name: "child1", label: "Child 1", parent: { name: "root" } },
      },
    ];
    const ancestorTerms = [
      { name: "root", label: "Root", parent: null },
      { name: "child1", label: "Child 1", parent: { name: "root" } },
    ];
    const fetcher = makeHierarchicalFetcher(ancestorTerms, groupByRows, {});

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher,
      "OntologyTable",
      null
    );

    expect(result.options).toHaveLength(1);
    expect(result.options[0].name).toBe("root");
    expect(result.options[0].count).toBe(3);
    expect(result.options[0].children).toHaveLength(1);
    expect(result.options[0].children![0].name).toBe("child1");
    expect(result.options[0].children![0].count).toBe(3);
  });

  it("rolls up counts from children for ONTOLOGY (non-array) — no _agg needed", async () => {
    const groupByRows = [
      {
        count: 4,
        disease: {
          name: "leafA",
          label: "Leaf A",
          parent: { name: "branch" },
        },
      },
      {
        count: 2,
        disease: {
          name: "leafB",
          label: "Leaf B",
          parent: { name: "branch" },
        },
      },
    ];
    const ancestorTerms = [
      { name: "branch", label: "Branch", parent: { name: "root" } },
      { name: "root", label: "Root", parent: null },
      { name: "leafA", label: "Leaf A", parent: { name: "branch" } },
      { name: "leafB", label: "Leaf B", parent: { name: "branch" } },
    ];
    const fetcher = makeHierarchicalFetcher(ancestorTerms, groupByRows, {});

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher,
      "OntologyTable",
      null
    );

    expect(result.options).toHaveLength(1);
    expect(result.options[0].name).toBe("root");
    expect(result.options[0].count).toBe(6);
    expect(result.options[0].children![0].name).toBe("branch");
    expect(result.options[0].children![0].count).toBe(6);

    const aggCalls = fetcher.mock.calls.filter(([_s, q]: [string, string]) =>
      q.includes("_agg")
    );
    expect(aggCalls).toHaveLength(0);
  });

  it("uses _agg queries for parent counts with ONTOLOGY_ARRAY", async () => {
    const groupByRows = [
      {
        count: 3,
        disease: {
          name: "child1",
          label: "Child 1",
          parent: { name: "root" },
        },
      },
    ];
    const ancestorTerms = [
      { name: "root", label: "Root", parent: null },
      { name: "child1", label: "Child 1", parent: { name: "root" } },
    ];
    const fetcher = makeHierarchicalFetcher(ancestorTerms, groupByRows, {
      root: 3,
    });

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY_ARRAY",
      {},
      fetcher,
      "OntologyTable",
      null
    );

    expect(result.options).toHaveLength(1);
    expect(result.options[0].name).toBe("root");
    expect(result.options[0].count).toBe(3);

    const aggCalls = fetcher.mock.calls.filter(([_s, q]: [string, string]) =>
      q.includes("_agg")
    );
    expect(aggCalls.length).toBeGreaterThan(0);
  });

  it("handles multiple ancestor levels returned in one query", async () => {
    const groupByRows = [
      {
        count: 2,
        disease: {
          name: "leaf",
          label: "Leaf",
          parent: { name: "mid" },
        },
      },
    ];
    const ancestorTerms = [
      { name: "root", label: "Root", parent: null },
      { name: "mid", label: "Mid", parent: { name: "root" } },
      { name: "leaf", label: "Leaf", parent: { name: "mid" } },
    ];
    const fetcher = makeHierarchicalFetcher(ancestorTerms, groupByRows, {});

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher,
      "OntologyTable",
      null
    );

    expect(result.options).toHaveLength(1);
    expect(result.options[0].name).toBe("root");
    expect(result.options[0].children![0].name).toBe("mid");
    expect(result.options[0].children![0].children![0].name).toBe("leaf");

    const ancestorQueryCalls = fetcher.mock.calls.filter(
      ([_s, q]: [string, string]) => q.includes("_match_any_including_parents")
    );
    expect(ancestorQueryCalls).toHaveLength(1);
  });

  it("does NOT fetch entire ontology table — uses filtered ancestor queries", async () => {
    const groupByRows = [
      {
        count: 1,
        disease: { name: "leaf", label: "Leaf", parent: { name: "root" } },
      },
    ];
    const ancestorTerms = [
      { name: "root", label: "Root", parent: null },
      { name: "leaf", label: "Leaf", parent: { name: "root" } },
    ];
    const fetcher = makeHierarchicalFetcher(ancestorTerms, groupByRows, {});

    await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher,
      "OntologyTable",
      null
    );

    const unfilteredTreeFetch = fetcher.mock.calls.find(
      ([_schema, query]: [string, string]) =>
        query.includes("OntologyTable {") && !query.includes("filter:")
    );
    expect(unfilteredTreeFetch).toBeUndefined();
  });

  it("uses refSchemaId for ancestor fetch queries", async () => {
    const groupByRows = [
      { count: 1, disease: { name: "termX", label: "Term X", parent: null } },
    ];
    const ancestorTerms = [{ name: "termX", label: "Term X", parent: null }];
    const fetcher = makeHierarchicalFetcher(ancestorTerms, groupByRows, {});

    await fetchCounts(
      "mainSchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher,
      "OntologyTable",
      "sharedSchema"
    );

    const ancestorFetchCall = fetcher.mock.calls.find(
      ([_schema, query]: [string, string]) =>
        query.includes("_match_any_including_parents")
    );
    expect(ancestorFetchCall).toBeDefined();
    expect(ancestorFetchCall![0]).toBe("sharedSchema");
  });

  it("falls back to groupBy when refTableId is not provided", async () => {
    const rows = [
      { count: 5, disease: { name: "termA", label: "Term A", parent: null } },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher
    );

    expect(fetcher).toHaveBeenCalledOnce();
    expect(result.options).toHaveLength(1);
    expect(result.options[0].name).toBe("termA");
    expect(result.options[0].count).toBe(5);
  });

  it("applies cross-filter to _agg parent count queries for ONTOLOGY_ARRAY", async () => {
    const groupByRows = [
      {
        count: 2,
        disease: {
          name: "child1",
          label: "Child 1",
          parent: { name: "parent1" },
        },
      },
    ];
    const ancestorTerms = [
      { name: "parent1", label: "Parent 1", parent: null },
      { name: "child1", label: "Child 1", parent: { name: "parent1" } },
    ];
    const crossFilter = { status: { equals: "active" } };
    const capturedAggQueries: string[] = [];

    const fetcher = vi
      .fn()
      .mockImplementation((_schemaId: string, query: string) => {
        if (query.includes("_match_any_including_parents")) {
          return Promise.resolve({ OntologyTable: ancestorTerms });
        }
        if (query.includes("_groupBy")) {
          return Promise.resolve({ Patient_groupBy: groupByRows });
        }
        if (query.includes("_agg")) {
          capturedAggQueries.push(query);
          return Promise.resolve({ Patient_agg: { count: 2 } });
        }
        return Promise.resolve({});
      });

    await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY_ARRAY",
      crossFilter,
      fetcher,
      "OntologyTable",
      null
    );

    expect(capturedAggQueries).toHaveLength(1);
    expect(capturedAggQueries[0]).toContain("status");
    expect(capturedAggQueries[0]).toContain("_match_any_including_children");
  });

  it("returns empty array when groupBy fetch fails", async () => {
    const fetcher = vi.fn().mockImplementation((_s: string, query: string) => {
      if (query.includes("_groupBy")) {
        return Promise.reject(new Error("network error"));
      }
      return Promise.resolve({});
    });

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher,
      "OntologyTable",
      null
    );

    expect(result.options).toEqual([]);
  });

  it("returns empty array when groupBy returns no rows", async () => {
    const fetcher = vi.fn().mockImplementation((_s: string, query: string) => {
      if (query.includes("_groupBy")) {
        return Promise.resolve({ Patient_groupBy: [] });
      }
      return Promise.resolve({});
    });

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY",
      {},
      fetcher,
      "OntologyTable",
      null
    );

    expect(result.options).toEqual([]);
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
        overlap: 0,
      },
      {
        name: "Registry",
        keyObject: { name: "Registry" },
        count: 3,
        overlap: 0,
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
      { name: "A, 1", keyObject: { id: "A", code: "1" }, count: 7, overlap: 0 },
      { name: "B, 2", keyObject: { id: "B", code: "2" }, count: 2, overlap: 0 },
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
        overlap: 0,
      },
      {
        name: "Bob",
        keyObject: { name: "Bob" },
        count: 3,
        overlap: 0,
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

describe("fetchCounts - delta semantics (overlap parameter)", () => {
  it("returns overlap counts for ONTOLOGY_ARRAY when crossFilterIncludeAll is provided", async () => {
    const soloRows = [
      {
        count: 6,
        ageGroup: { name: "Adult", label: "Adult", parent: null },
      },
      {
        count: 8,
        ageGroup: { name: "Adolescent", label: "Adolescent", parent: null },
      },
    ];
    const overlapRows = [
      {
        count: 2,
        ageGroup: { name: "Adult", label: "Adult", parent: null },
      },
      {
        count: 8,
        ageGroup: { name: "Adolescent", label: "Adolescent", parent: null },
      },
    ];

    let soloCallDone = false;
    const fetcher = vi.fn().mockImplementation((_s: string, query: string) => {
      if (query.includes("_groupBy")) {
        if (!soloCallDone) {
          soloCallDone = true;
          return Promise.resolve({ Patient_groupBy: soloRows });
        }
        return Promise.resolve({ Patient_groupBy: overlapRows });
      }
      return Promise.resolve({});
    });

    const crossFilterExcludeSelf = {};
    const crossFilterIncludeAll = {
      ageGroup: { _match_any_including_children: ["Adolescent"] },
    };

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "ageGroup",
      "ONTOLOGY_ARRAY",
      crossFilterExcludeSelf,
      fetcher,
      undefined,
      undefined,
      undefined,
      crossFilterIncludeAll
    );

    const adult = result.options.find((o) => o.name === "Adult");
    const adolescent = result.options.find((o) => o.name === "Adolescent");
    expect(adult).toBeDefined();
    expect(adult!.count).toBe(6);
    expect(adult!.overlap).toBe(2);
    expect(adolescent).toBeDefined();
    expect(adolescent!.count).toBe(8);
    expect(adolescent!.overlap).toBe(8);
  });

  it("skips overlap groupBy and returns overlap=0 everywhere when crossFilterIncludeAll is undefined", async () => {
    const rows = [
      {
        count: 6,
        ageGroup: { name: "Adult", label: "Adult", parent: null },
      },
    ];
    const fetcher = vi.fn().mockResolvedValue({ Patient_groupBy: rows });

    const result = await fetchCounts(
      "mySchema",
      "Patient",
      "ageGroup",
      "ONTOLOGY_ARRAY",
      {},
      fetcher
    );

    const groupByCalls = fetcher.mock.calls.filter(
      ([_s, q]: [string, string]) => q.includes("_groupBy")
    );
    expect(groupByCalls).toHaveLength(1);

    const adult = result.options.find((o) => o.name === "Adult");
    expect(adult!.overlap).toBe(0);
  });

  it("uses _match_any_including_children agg against full filter for ONTOLOGY_ARRAY parent overlap", async () => {
    const soloGroupByRows = [
      {
        count: 3,
        disease: {
          name: "child1",
          label: "Child 1",
          parent: { name: "parent1" },
        },
      },
    ];
    const overlapGroupByRows = [
      {
        count: 2,
        disease: {
          name: "child1",
          label: "Child 1",
          parent: { name: "parent1" },
        },
      },
    ];
    const ancestorTerms = [
      { name: "parent1", label: "Parent 1", parent: null },
      { name: "child1", label: "Child 1", parent: { name: "parent1" } },
    ];

    const aggQueries: string[] = [];
    let soloGroupByDone = false;

    const fetcher = vi.fn().mockImplementation((_s: string, query: string) => {
      if (query.includes("_match_any_including_parents")) {
        return Promise.resolve({ OntologyTable: ancestorTerms });
      }
      if (query.includes("_groupBy")) {
        if (!soloGroupByDone) {
          soloGroupByDone = true;
          return Promise.resolve({ Patient_groupBy: soloGroupByRows });
        }
        return Promise.resolve({ Patient_groupBy: overlapGroupByRows });
      }
      if (query.includes("_agg")) {
        aggQueries.push(query);
        return Promise.resolve({ Patient_agg: { count: 3 } });
      }
      return Promise.resolve({});
    });

    const crossFilterIncludeAll = { otherCol: { equals: "something" } };

    await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY_ARRAY",
      {},
      fetcher,
      "OntologyTable",
      null,
      undefined,
      crossFilterIncludeAll
    );

    const overlapAggQueries = aggQueries.filter(
      (q) =>
        q.includes("_match_any_including_children") && q.includes("otherCol")
    );
    expect(overlapAggQueries.length).toBeGreaterThan(0);
  });

  it("keeps the column's own selection in the parent overlap agg query", async () => {
    const groupByRows = [
      {
        count: 2,
        disease: {
          name: "child1",
          label: "Child 1",
          parent: { name: "parent1" },
        },
      },
    ];
    const ancestorTerms = [
      { name: "parent1", label: "Parent 1", parent: null },
      { name: "child1", label: "Child 1", parent: { name: "parent1" } },
      { name: "child2", label: "Child 2", parent: { name: "parent1" } },
    ];
    const aggQueries: string[] = [];
    const fetcher = vi.fn().mockImplementation((_s: string, query: string) => {
      if (query.includes("_match_any_including_parents")) {
        return Promise.resolve({ OntologyTable: ancestorTerms });
      }
      if (query.includes("_groupBy")) {
        return Promise.resolve({ Patient_groupBy: groupByRows });
      }
      if (query.includes("_agg")) {
        aggQueries.push(query);
        return Promise.resolve({ Patient_agg: { count: 2 } });
      }
      return Promise.resolve({});
    });
    const crossFilterIncludeAll = { disease: { equals: [{ name: "child1" }] } };

    await fetchCounts(
      "mySchema",
      "Patient",
      "disease",
      "ONTOLOGY_ARRAY",
      {},
      fetcher,
      "OntologyTable",
      null,
      undefined,
      crossFilterIncludeAll
    );

    expect(aggQueries).toContainEqual(
      expect.stringContaining(
        '_and: [{disease: {equals: [{name: "child1"}]}}, {disease: {_match_any_including_children: ["parent1"]}}]'
      )
    );
    expect(crossFilterIncludeAll).toEqual({
      disease: { equals: [{ name: "child1" }] },
    });
  });

  it("keeps a nested parent term and its sibling filter on the same ref row", async () => {
    const groupByRows = [
      {
        count: 2,
        orders: {
          disease: {
            name: "child1",
            label: "Child 1",
            parent: { name: "parent1" },
          },
        },
      },
    ];
    const ancestorTerms = [
      { name: "parent1", label: "Parent 1", parent: null },
      { name: "child1", label: "Child 1", parent: { name: "parent1" } },
      { name: "child2", label: "Child 2", parent: { name: "parent1" } },
    ];
    const aggQueries: string[] = [];
    const fetcher = vi.fn().mockImplementation((_s: string, query: string) => {
      if (query.includes("_match_any_including_parents")) {
        return Promise.resolve({ OntologyTable: ancestorTerms });
      }
      if (query.includes("_groupBy")) {
        return Promise.resolve({ Patient_groupBy: groupByRows });
      }
      if (query.includes("_agg")) {
        aggQueries.push(query);
        return Promise.resolve({ Patient_agg: { count: 2 } });
      }
      return Promise.resolve({});
    });
    const crossFilter = { orders: { status: { equals: ["open"] } } };
    const crossFilterIncludeAll = {
      orders: {
        status: { equals: ["open"] },
        disease: { equals: [{ name: "child1" }] },
      },
    };

    await fetchCounts(
      "mySchema",
      "Patient",
      "orders.disease",
      "ONTOLOGY_ARRAY",
      crossFilter,
      fetcher,
      "OntologyTable",
      null,
      undefined,
      crossFilterIncludeAll
    );

    const mergedParentFilter =
      '{orders: {status: {equals: ["open"]}, disease: {_match_any_including_children: ["parent1"]}}}';
    expect(aggQueries).toContainEqual(
      expect.stringContaining(`_agg(filter: ${mergedParentFilter})`)
    );
    expect(aggQueries).toContainEqual(
      expect.stringContaining(
        `_and: [{orders: {status: {equals: ["open"]}, disease: {equals: [{name: "child1"}]}}}, ${mergedParentFilter}]`
      )
    );
    expect(crossFilter).toEqual({ orders: { status: { equals: ["open"] } } });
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
        { name: "true", label: "Yes", count: 4, overlap: 0 },
        { name: "false", label: "No", count: 2, overlap: 0 },
        { name: "_null_", label: "Not set", count: 7, overlap: 0 },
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
