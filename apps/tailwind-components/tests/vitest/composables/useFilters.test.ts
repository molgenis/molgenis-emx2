import { mockNuxtImport } from "@nuxt/test-utils/runtime";
import { describe, it, expect, vi, beforeEach } from "vitest";
import { reactive, ref, nextTick } from "vue";
import { flushPromises } from "@vue/test-utils";
import type { IColumn } from "../../../../metadata-utils/src/types";

vi.mock("../../../app/composables/fetchGraphql", () => ({
  default: vi.fn().mockResolvedValue({}),
}));

vi.mock("../../../app/composables/fetchTableMetadata", () => ({
  default: vi.fn().mockResolvedValue({ columns: [] }),
}));

const mockSetup = vi.hoisted(() => {
  const useRouteMock = vi.fn(() => ({ query: reactive({}) }));
  const useRouterMock = vi.fn(() => ({
    replace: vi.fn(),
    beforeEach: vi.fn(),
    beforeResolve: vi.fn(),
    afterEach: vi.fn(),
    options: {},
  }));
  const useStateMock = vi.fn();
  const useAsyncDataMock = vi.fn();

  return { useRouteMock, useRouterMock, useStateMock, useAsyncDataMock };
});

mockNuxtImport("useRoute", () => mockSetup.useRouteMock);
mockNuxtImport("useRouter", () => mockSetup.useRouterMock);
mockNuxtImport("useState", () =>
  vi.fn((key, init) => mockSetup.useStateMock(key, init))
);
mockNuxtImport("useAsyncData", () => mockSetup.useAsyncDataMock);

import {
  useFilters,
  MG_FILTERS_PARAM,
  preserveExternalQueryParams,
} from "../../../app/composables/useFilters";
import { SEARCH_PARAM } from "../../../app/utils/filterUrlParams";
import { computeDefaultFilters } from "../../../app/utils/filterUtils";

const ontologyColumn: IColumn = {
  id: "status",
  label: "Status",
  columnType: "ONTOLOGY",
};

const intColumn: IColumn = {
  id: "age",
  label: "Age",
  columnType: "INT",
};

const stringColumn: IColumn = {
  id: "name",
  label: "Name",
  columnType: "STRING",
};

const boolColumn: IColumn = {
  id: "active",
  label: "Active",
  columnType: "BOOL",
};

const allColumns: IColumn[] = [
  ontologyColumn,
  intColumn,
  stringColumn,
  boolColumn,
];

function setupMockRouter(queryInit: Record<string, string> = {}) {
  const mockQuery: Record<string, string | undefined> = reactive({
    ...queryInit,
  });
  const replaceCalls: Array<{ query: Record<string, unknown> }> = [];

  mockSetup.useRouteMock.mockReturnValue({ query: mockQuery });
  mockSetup.useRouterMock.mockReturnValue({
    replace: (opts: any) => {
      replaceCalls.push(opts);
      const newQuery: Record<string, string | undefined> = opts.query ?? {};
      for (const key of Object.keys(mockQuery)) {
        if (!(key in newQuery)) delete mockQuery[key];
      }
      Object.assign(mockQuery, newQuery);
    },
  });

  return { mockQuery, replaceCalls };
}

function makeUrlSync(queryInit: Record<string, string> = {}) {
  return setupMockRouter(queryInit);
}

beforeEach(() => {
  mockSetup.useRouteMock.mockReturnValue({ query: reactive({}) });
  mockSetup.useRouterMock.mockReturnValue({ replace: vi.fn() });
  sessionStorage.clear();
});

describe("useFilters — filter state management", () => {
  it("starts with empty filter states", () => {
    const columns = ref(allColumns);
    const { filterStates } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(filterStates.value.size).toBe(0);
  });

  it("setFilter adds a filter", () => {
    const columns = ref(allColumns);
    const { filterStates, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setFilter("status", { operator: "equals", value: ["active"] });
    expect(filterStates.value.has("status")).toBe(true);
    expect(filterStates.value.get("status")?.value).toEqual(["active"]);
  });

  it("removeFilter removes a filter", () => {
    const columns = ref(allColumns);
    const { filterStates, setFilter, removeFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setFilter("status", { operator: "equals", value: ["active"] });
    removeFilter("status");
    expect(filterStates.value.has("status")).toBe(false);
  });

  it("setFilter with null removes filter", () => {
    const columns = ref(allColumns);
    const { filterStates, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setFilter("status", { operator: "equals", value: ["active"] });
    setFilter("status", null);
    expect(filterStates.value.has("status")).toBe(false);
  });

  it("clearFilters removes all filters and search", () => {
    const columns = ref(allColumns);
    const { filterStates, searchValue, setFilter, setSearch, clearFilters } =
      useFilters(columns, { schemaId: "test", tableId: "table1" });
    setFilter("status", { operator: "equals", value: ["active"] });
    setSearch("hello");
    clearFilters();
    expect(filterStates.value.size).toBe(0);
    expect(searchValue.value).toBe("");
  });

  it("setSearch updates searchValue", () => {
    const columns = ref(allColumns);
    const { searchValue, setSearch } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setSearch("diabetes");
    expect(searchValue.value).toBe("diabetes");
  });
});

describe("useFilters — activeFilters computation", () => {
  it("returns empty array when no filters active", () => {
    const columns = ref(allColumns);
    const { activeFilters } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(activeFilters.value).toEqual([]);
  });

  it("builds active filter with labelParts and displayValue", () => {
    const columns = ref(allColumns);
    const { activeFilters, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setFilter("status", { operator: "equals", value: ["active"] });
    expect(activeFilters.value).toHaveLength(1);
    expect(activeFilters.value[0]!.columnId).toBe("status");
    expect(activeFilters.value[0]!.labelParts).toEqual(["Status"]);
    expect(activeFilters.value[0]!.displayValue).toBe("active");
  });

  it("shows count in displayValue when multiple values", () => {
    const columns = ref(allColumns);
    const { activeFilters, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setFilter("status", { operator: "equals", value: ["active", "inactive"] });
    expect(activeFilters.value[0]!.displayValue).toBe("2");
    expect(activeFilters.value[0]!.values).toEqual(["active", "inactive"]);
  });

  it("falls back to columnId as labelParts when column has no label", () => {
    const columns = ref<IColumn[]>([
      { id: "status", columnType: "ONTOLOGY" } as IColumn,
    ]);
    const { activeFilters, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setFilter("status", { operator: "equals", value: ["active"] });
    expect(activeFilters.value[0]!.labelParts).toEqual(["status"]);
  });
});

describe("useFilters — gqlFilter computation", () => {
  it("returns empty filter when no filters or search", () => {
    const columns = ref(allColumns);
    const { gqlFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(gqlFilter.value).toEqual({});
  });

  it("includes _search when searchValue set", () => {
    const columns = ref(allColumns);
    const { gqlFilter, setSearch } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setSearch("diabetes");
    expect(gqlFilter.value._search).toBe("diabetes");
  });

  it("builds filter from set filters", () => {
    const columns = ref(allColumns);
    const { gqlFilter, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setFilter("age", { operator: "between", value: [[10, 50]] });
    expect((gqlFilter.value as any).age).toBeDefined();
  });
});

const refColumn: IColumn = {
  id: "category",
  label: "Category",
  columnType: "REF",
  refTableId: "Category",
};

const selectColumn: IColumn = {
  id: "contactPoint",
  label: "Contact Point",
  columnType: "SELECT",
  refTableId: "Persons",
};

const multiselectColumn: IColumn = {
  id: "tags",
  label: "Tags",
  columnType: "MULTISELECT",
  refTableId: "Tag",
};

describe("useFilters — visibility management", () => {
  it("defaults include ONTOLOGY columns but exclude BOOL/REF", () => {
    const columnsWithRef = ref([...allColumns, refColumn]);
    const { visibleFilterIds } = useFilters(columnsWithRef, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(visibleFilterIds.value).toContain("status");
    expect(visibleFilterIds.value).not.toContain("active");
    expect(visibleFilterIds.value).not.toContain("category");
    expect(visibleFilterIds.value).not.toContain("name");
    expect(visibleFilterIds.value).not.toContain("age");
  });

  it("defaults include SELECT but exclude MULTISELECT", () => {
    const columnsWithSelect = ref([
      ...allColumns,
      selectColumn,
      multiselectColumn,
    ]);
    const { visibleFilterIds } = useFilters(columnsWithSelect, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(visibleFilterIds.value).toContain("contactPoint");
    expect(visibleFilterIds.value).not.toContain("tags");
  });

  it("toggleFilter adds a non-visible column", () => {
    const columns = ref(allColumns);
    const { visibleFilterIds, toggleFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(visibleFilterIds.value).not.toContain("age");
    toggleFilter("age");
    expect(visibleFilterIds.value).toContain("age");
  });

  it("toggleFilter removes a visible column", () => {
    const columns = ref(allColumns);
    const { visibleFilterIds, toggleFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(visibleFilterIds.value).toContain("status");
    toggleFilter("status");
    expect(visibleFilterIds.value).not.toContain("status");
  });

  it("toggleFilter also removes filter when hiding column", () => {
    const columns = ref(allColumns);
    const { visibleFilterIds, filterStates, setFilter, toggleFilter } =
      useFilters(columns, { schemaId: "test", tableId: "table1" });
    setFilter("status", { operator: "equals", value: ["active"] });
    expect(filterStates.value.has("status")).toBe(true);
    toggleFilter("status");
    expect(visibleFilterIds.value).not.toContain("status");
    expect(filterStates.value.has("status")).toBe(false);
  });

  it("resetFilters restores defaults and clears filters", () => {
    const columns = ref(allColumns);
    const {
      visibleFilterIds,
      filterStates,
      setFilter,
      toggleFilter,
      resetFilters,
    } = useFilters(columns, { schemaId: "test", tableId: "table1" });
    setFilter("status", { operator: "equals", value: ["active"] });
    toggleFilter("age");
    resetFilters();
    expect(filterStates.value.size).toBe(0);
    expect(visibleFilterIds.value).not.toContain("age");
  });
});

describe("useFilters — URL sync", () => {
  it("reads initial filters from URL", () => {
    makeUrlSync({ status: "active" });
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { filterStates } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });
    expect(filterStates.value.has("status")).toBe(true);
  });

  it("setFilter updates URL", () => {
    const { replaceCalls } = makeUrlSync();
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });
    setFilter("status", { operator: "equals", value: ["active"] });
    expect(replaceCalls.length).toBeGreaterThan(0);
  });

  it("reads mg_filters from URL for visible filter set", () => {
    makeUrlSync({
      [MG_FILTERS_PARAM]: "status,active",
    });
    const columns = ref(allColumns);
    const { visibleFilterIds } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });
    expect(visibleFilterIds.value).toContain("status");
    expect(visibleFilterIds.value).toContain("active");
  });

  it("shows every filter from mg_filters, without a maximum", () => {
    const manyColumns = Array.from(
      { length: 30 },
      (_, index): IColumn => ({
        id: `column${index}`,
        label: `column ${index}`,
        columnType: "STRING",
      })
    );
    makeUrlSync({
      [MG_FILTERS_PARAM]: manyColumns.map((column) => column.id).join(","),
    });
    const { visibleFilterIds, toggleFilter } = useFilters(ref(manyColumns), {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });
    expect(visibleFilterIds.value).toHaveLength(30);

    toggleFilter("column29");
    toggleFilter("column29");
    expect(visibleFilterIds.value).toHaveLength(30);
    expect(visibleFilterIds.value).toContain("column29");
  });

  it("clearFilters removes filter params from URL", () => {
    const { replaceCalls } = makeUrlSync({ status: "active" });
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { clearFilters } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });
    clearFilters();
    const lastCall = replaceCalls[replaceCalls.length - 1];
    expect(lastCall?.query?.["status"]).toBeUndefined();
  });

  it("preserves non-filter URL params", () => {
    const { replaceCalls } = makeUrlSync({
      _page: "3",
      _sort: "name",
    });
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });
    setFilter("status", { operator: "equals", value: ["active"] });
    const lastCall = replaceCalls[replaceCalls.length - 1];
    expect(lastCall?.query?.["_page"]).toBe("3");
    expect(lastCall?.query?.["_sort"]).toBe("name");
  });

  it("setSearch writes _search to URL", () => {
    const { replaceCalls } = makeUrlSync();
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { setSearch } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });
    setSearch("diabetes");
    const lastCall = replaceCalls[replaceCalls.length - 1];
    expect(lastCall?.query?.["_search"]).toBe("diabetes");
  });
});

describe("useFilters — defaultFilters option", () => {
  it("uses defaultFilters as initial visible set when urlSync has no mg_filters param", () => {
    const columns = ref(allColumns);
    const { visibleFilterIds } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ["name", "age"],
    });
    expect(visibleFilterIds.value).toEqual(["name", "age"]);
  });

  it("resetFilters restores defaultFilters when provided", () => {
    const columns = ref(allColumns);
    const { visibleFilterIds, toggleFilter, resetFilters } = useFilters(
      columns,
      {
        schemaId: "test",
        tableId: "table1",
        defaultFilters: ["name", "age"],
      }
    );
    toggleFilter("status");
    resetFilters();
    expect(visibleFilterIds.value).toEqual(["name", "age"]);
  });
});

describe("useFilters — visibleColumns synthesis", () => {
  it("returns real column for direct id and synthesized column for nested meta id", () => {
    const countryColumn: IColumn = {
      id: "country",
      label: "Country",
      columnType: "ONTOLOGY",
    };
    const columns = ref<IColumn[]>([countryColumn]);
    const { visibleColumns, toggleFilter, registerNestedColumn } = useFilters(
      columns,
      {
        schemaId: "test",
        tableId: "table1",
        defaultFilters: ["country"],
      }
    );

    registerNestedColumn("contact.email", {
      labelParts: ["Contact", "Email"],
      columnType: "STRING",
    });
    toggleFilter("contact.email");

    const result = visibleColumns.value;
    expect(result).toHaveLength(2);

    const realCol = result.find((c) => c.id === "country");
    expect(realCol).toMatchObject(countryColumn);

    const synthesized = result.find((c) => c.id === "contact.email");
    expect(synthesized).toEqual({
      id: "contact.email",
      label: "Contact / Email",
      columnType: "STRING",
      table: "table1",
      position: 0,
    });
  });
});

describe("useFilters — nested column meta", () => {
  it("registerNestedColumn stores meta accessible via nestedColumnMeta", () => {
    const columns = ref(allColumns);
    const { nestedColumnMeta, registerNestedColumn } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    registerNestedColumn("publisher.country", {
      labelParts: ["publisher", "country"],
      columnType: "ONTOLOGY",
    });
    expect(nestedColumnMeta.value.get("publisher.country")).toEqual({
      labelParts: ["publisher", "country"],
      columnType: "ONTOLOGY",
    });
  });

  it("setFilter with dotted path stores value correctly", () => {
    const columns = ref(allColumns);
    const { filterStates, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    setFilter("publisher.country", { operator: "equals", value: ["NL"] });
    expect(filterStates.value.has("publisher.country")).toBe(true);
    expect(filterStates.value.get("publisher.country")?.value).toEqual(["NL"]);
  });

  it("gqlFilter for nested ontology uses columnTypeMap to produce _match_any_including_children", () => {
    const refColumn: IColumn = {
      id: "publisher",
      label: "Publisher",
      columnType: "REF",
      refTableId: "Organisation",
    } as IColumn;
    const columns = ref([...allColumns, refColumn]);
    const { gqlFilter, setFilter, registerNestedColumn } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    registerNestedColumn("publisher.country", {
      labelParts: ["publisher", "country"],
      columnType: "ONTOLOGY",
    });
    setFilter("publisher.country", {
      operator: "equals",
      value: ["NL"],
    });
    expect(
      (gqlFilter.value as any).publisher?.country?._match_any_including_children
    ).toEqual(["NL"]);
  });
});

describe("useFilters — hydrateNestedFilters", () => {
  it("resolves dotted filter id into nestedColumnMeta using rawColumns", async () => {
    const { default: fetchTableMetadata } = await import(
      "../../../app/composables/fetchTableMetadata"
    );
    const refColumn: IColumn = {
      id: "publisher",
      label: "Publisher",
      columnType: "REF",
      refTableId: "Organisation",
    } as IColumn;
    const orgCountryColumn: IColumn = {
      id: "country",
      label: "Country",
      columnType: "ONTOLOGY",
    } as IColumn;
    vi.mocked(fetchTableMetadata).mockResolvedValue({
      columns: [orgCountryColumn],
    } as any);

    const columns = ref([refColumn]);
    const { nestedColumnMeta } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ["publisher.country"],
    });

    await flushPromises();

    const meta = nestedColumnMeta.value.get("publisher.country");
    expect(meta?.labelParts).toEqual(["Publisher", "Country"]);
    expect(meta?.columnType).toBe("ONTOLOGY");
  });

  it("skips dotted ids already in nestedColumnMeta", async () => {
    const { default: fetchTableMetadata } = await import(
      "../../../app/composables/fetchTableMetadata"
    );
    vi.mocked(fetchTableMetadata).mockClear();

    const parentCol: IColumn = {
      id: "a",
      label: "A",
      columnType: "REF",
      refTableId: "ATable",
    } as IColumn;

    const rawColumns = ref<IColumn[]>([]);
    const { registerNestedColumn } = useFilters(rawColumns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ["a.b"],
    });

    registerNestedColumn("a.b", {
      labelParts: ["A", "B"],
      columnType: "STRING",
    });
    rawColumns.value = [parentCol];
    await flushPromises();

    expect(fetchTableMetadata).not.toHaveBeenCalled();
  });

  it("resolves nested column metadata when rawColumns populates after URL-init with dotted mg_filters", async () => {
    const { default: fetchTableMetadata } = await import(
      "../../../app/composables/fetchTableMetadata"
    );
    const subpopulationsColumn: IColumn = {
      id: "subpopulations",
      label: "Subpopulations",
      columnType: "REF",
      refTableId: "Subpopulations",
    } as IColumn;
    const ageGroupsColumn: IColumn = {
      id: "ageGroups",
      label: "Age Groups",
      columnType: "ONTOLOGY",
    } as IColumn;
    vi.mocked(fetchTableMetadata).mockResolvedValue({
      columns: [ageGroupsColumn],
    } as any);

    makeUrlSync({
      [MG_FILTERS_PARAM]: "subpopulations.ageGroups",
    });
    const rawColumns = ref<IColumn[]>([]);

    const { nestedColumnMeta } = useFilters(rawColumns, {
      schemaId: "catalogue-demo",
      tableId: "Collections",
      urlSync: true,
    });

    await flushPromises();
    expect(
      nestedColumnMeta.value.get("subpopulations.ageGroups")
    ).toBeUndefined();

    rawColumns.value = [subpopulationsColumn];
    await flushPromises();
    await nextTick();

    const meta = nestedColumnMeta.value.get("subpopulations.ageGroups");
    expect(meta?.columnType).toBe("ONTOLOGY");
  });

  it("resolves nested REF leaf column type when rawColumns populates after URL-init", async () => {
    const { default: fetchTableMetadata } = await import(
      "../../../app/composables/fetchTableMetadata"
    );
    const parentColumn: IColumn = {
      id: "parent",
      label: "Parent",
      columnType: "REF",
      refTableId: "ParentTable",
    } as IColumn;
    const refLeafColumn: IColumn = {
      id: "someRef",
      label: "Some Ref",
      columnType: "REF",
    } as IColumn;
    vi.mocked(fetchTableMetadata).mockResolvedValue({
      columns: [refLeafColumn],
    } as any);

    makeUrlSync({
      [MG_FILTERS_PARAM]: "parent.someRef",
    });
    const rawColumns = ref<IColumn[]>([]);

    const { nestedColumnMeta } = useFilters(rawColumns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    await flushPromises();
    expect(nestedColumnMeta.value.get("parent.someRef")).toBeUndefined();

    rawColumns.value = [parentColumn];
    await flushPromises();
    await nextTick();

    const meta = nestedColumnMeta.value.get("parent.someRef");
    expect(meta?.columnType).toBe("REF");
  });

  it("resolves nested DATE leaf column type when rawColumns populates after URL-init", async () => {
    const { default: fetchTableMetadata } = await import(
      "../../../app/composables/fetchTableMetadata"
    );
    const parentColumn: IColumn = {
      id: "parent",
      label: "Parent",
      columnType: "REF",
      refTableId: "ParentTable",
    } as IColumn;
    const dateLeafColumn: IColumn = {
      id: "someDate",
      label: "Some Date",
      columnType: "DATE",
    } as IColumn;
    vi.mocked(fetchTableMetadata).mockResolvedValue({
      columns: [dateLeafColumn],
    } as any);

    makeUrlSync({
      [MG_FILTERS_PARAM]: "parent.someDate",
    });
    const rawColumns = ref<IColumn[]>([]);

    const { nestedColumnMeta } = useFilters(rawColumns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    await flushPromises();
    expect(nestedColumnMeta.value.get("parent.someDate")).toBeUndefined();

    rawColumns.value = [parentColumn];
    await flushPromises();
    await nextTick();

    const meta = nestedColumnMeta.value.get("parent.someDate");
    expect(meta?.columnType).toBe("DATE");
  });
});

describe("useFilters — AbortController per column", () => {
  it("aborts prior in-flight count request when a second refetch fires for the same column", async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );

    let resolveFirst!: (value: any) => void;
    const firstCallSignals: AbortSignal[] = [];

    vi.mocked(fetchGraphql).mockImplementation(
      (
        _schema: string,
        _query: string,
        _vars: any,
        opts?: { signal?: AbortSignal }
      ) => {
        if (opts?.signal) firstCallSignals.push(opts.signal);
        return new Promise((resolve) => {
          resolveFirst = resolve;
        });
      }
    );

    const columns = ref<IColumn[]>([ontologyColumn]);
    useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });

    await flushPromises();

    const signal = firstCallSignals[0];
    expect(signal).toBeDefined();
    expect(signal?.aborted).toBe(false);

    columns.value = [...columns.value];
    await flushPromises();

    expect(signal?.aborted).toBe(true);

    vi.mocked(fetchGraphql).mockResolvedValue({});
    resolveFirst({ data: {} });
  });
});

describe("useFilters — count integration", () => {
  it("getCountedOptions offers the values of an enum column without a query", () => {
    const enumColumn: IColumn = {
      id: "status",
      label: "Status",
      columnType: "ENUM",
      allowedValues: ["open", "closed"],
    };
    const columns = ref<IColumn[]>([enumColumn]);
    const { getCountedOptions } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(getCountedOptions("status").value.map((o) => o.name)).toEqual([
      "open",
      "closed",
    ]);
  });

  it("getCountedOptions offers the values of an enum column reached through a ref", () => {
    const columns = ref<IColumn[]>([intColumn]);
    const { getCountedOptions, registerNestedColumn } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    registerNestedColumn("pet.status", {
      labelParts: ["Pet", "Status"],
      columnType: "ENUM_ARRAY",
      allowedValues: ["open", "closed"],
    });
    expect(getCountedOptions("pet.status").value.map((o) => o.name)).toEqual([
      "open",
      "closed",
    ]);
  });

  it("getCountedOptions returns empty array initially", () => {
    const columns = ref<IColumn[]>([intColumn]);
    const { getCountedOptions } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    const opts = getCountedOptions("age");
    expect(opts.value).toEqual([]);
  });

  it("isCountLoading returns false for non-countable column type", () => {
    const columns = ref<IColumn[]>([intColumn]);
    const { isCountLoading } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    expect(isCountLoading("age").value).toBe(false);
  });
});

describe("useFilters — collapsed state", () => {
  it("first 5 visible filters are not collapsed by default", () => {
    const ids = ["a", "b", "c", "d", "e"];
    const columns = ref<IColumn[]>(
      ids.map((id) => ({ id, label: id, columnType: "ONTOLOGY" }))
    );
    const { isCollapsed } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });
    for (const id of ids) {
      expect(isCollapsed(id)).toBe(false);
    }
  });

  it("filters beyond index 5 are collapsed by default", () => {
    const ids = ["a", "b", "c", "d", "e", "f", "g"];
    const columns = ref<IColumn[]>(
      ids.map((id) => ({ id, label: id, columnType: "ONTOLOGY" }))
    );
    const { isCollapsed } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
    });
    expect(isCollapsed("f")).toBe(true);
    expect(isCollapsed("g")).toBe(true);
  });

  it("filters beyond index 5 with active filter state are not collapsed", () => {
    const ids = ["a", "b", "c", "d", "e", "f"];
    makeUrlSync({ f: "something" });
    const columns = ref<IColumn[]>(
      ids.map((id) => ({ id, label: id, columnType: "ONTOLOGY" }))
    );
    const { isCollapsed } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
      urlSync: true,
    });
    expect(isCollapsed("f")).toBe(false);
  });

  it("toggleCollapse collapses an expanded section", () => {
    const columns = ref<IColumn[]>([
      { id: "a", label: "a", columnType: "ONTOLOGY" },
    ]);
    const { isCollapsed, toggleCollapse } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ["a"],
    });
    expect(isCollapsed("a")).toBe(false);
    toggleCollapse("a");
    expect(isCollapsed("a")).toBe(true);
  });

  it("toggleCollapse expands a collapsed section", () => {
    const ids = ["a", "b", "c", "d", "e", "f"];
    const columns = ref<IColumn[]>(
      ids.map((id) => ({ id, label: id, columnType: "ONTOLOGY" }))
    );
    const { isCollapsed, toggleCollapse } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
    });
    expect(isCollapsed("f")).toBe(true);
    toggleCollapse("f");
    expect(isCollapsed("f")).toBe(false);
  });

  it("defaultCollapsed option overrides auto-collapse rule", () => {
    const ids = ["a", "b", "c", "d", "e", "f"];
    const columns = ref<IColumn[]>(
      ids.map((id) => ({ id, label: id, columnType: "ONTOLOGY" }))
    );
    const { isCollapsed } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
      defaultCollapsed: ["b", "d"],
    });
    expect(isCollapsed("a")).toBe(false);
    expect(isCollapsed("b")).toBe(true);
    expect(isCollapsed("c")).toBe(false);
    expect(isCollapsed("d")).toBe(true);
    expect(isCollapsed("f")).toBe(false);
  });

  it("reads mg_collapsed from sessionStorage on init", () => {
    const ids = ["a", "b", "c"];
    sessionStorage.setItem("mg_collapsed:test:table1", "a,c");
    const columns = ref<IColumn[]>(
      ids.map((id) => ({ id, label: id, columnType: "ONTOLOGY" }))
    );
    const { isCollapsed } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
    });
    expect(isCollapsed("a")).toBe(true);
    expect(isCollapsed("b")).toBe(false);
    expect(isCollapsed("c")).toBe(true);
    sessionStorage.removeItem("mg_collapsed:test:table1");
  });

  it("toggleCollapse persists to sessionStorage", () => {
    const ids = ["a", "b", "c"];
    const columns = ref<IColumn[]>(
      ids.map((id) => ({ id, label: id, columnType: "ONTOLOGY" }))
    );
    const { toggleCollapse } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
    });
    toggleCollapse("a");
    expect(sessionStorage.getItem("mg_collapsed:test:table1")).toContain("a");
    sessionStorage.removeItem("mg_collapsed:test:table1");
  });

  it("removes mg_collapsed from sessionStorage when all sections expanded", () => {
    const ids = ["a"];
    sessionStorage.setItem("mg_collapsed:test:table1", "a");
    const columns = ref<IColumn[]>([
      { id: "a", label: "a", columnType: "ONTOLOGY" },
    ]);
    const { toggleCollapse } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
    });
    toggleCollapse("a");
    expect(sessionStorage.getItem("mg_collapsed:test:table1")).toBeNull();
  });

  it("toggleCollapse does not touch URL params", () => {
    const ids = ["a"];
    const { replaceCalls } = makeUrlSync({
      page: "2",
      sort: "name",
    });
    const columns = ref<IColumn[]>([
      { id: "a", label: "a", columnType: "ONTOLOGY" },
    ]);
    const { toggleCollapse } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
      urlSync: true,
    });
    const callCountBefore = replaceCalls.length;
    toggleCollapse("a");
    expect(replaceCalls.length).toBe(callCountBefore);
    sessionStorage.removeItem("mg_collapsed:test:table1");
  });

  it("applies first-5 rule when sessionStorage has no collapsed entry", () => {
    const ids = ["a", "b", "c", "d", "e", "f", "g"];
    const columns = ref<IColumn[]>(
      ids.map((id) => ({ id, label: id, columnType: "ONTOLOGY" }))
    );
    const { isCollapsed } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ids,
    });
    expect(isCollapsed("a")).toBe(false);
    expect(isCollapsed("f")).toBe(true);
  });
});

describe("useFilters — H5 regression: Reset and Clear URL behavior", () => {
  it("Reset clears mg_filters from URL and unsets userHasCustomized", async () => {
    const { replaceCalls } = makeUrlSync({
      [MG_FILTERS_PARAM]: "status,name",
    });
    const columns = ref<IColumn[]>([ontologyColumn, stringColumn]);

    const { resetFilters, visibleFilterIds } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    resetFilters();
    await nextTick();

    const lastCall = replaceCalls[replaceCalls.length - 1];
    expect(lastCall?.query?.[MG_FILTERS_PARAM]).toBeUndefined();

    const defaultIds = computeDefaultFilters([ontologyColumn, stringColumn]);
    expect(visibleFilterIds.value).toEqual(defaultIds);
  });

  it("Clear when not customised does not write mg_filters to URL", () => {
    const { replaceCalls } = makeUrlSync({});
    const columns = ref<IColumn[]>([ontologyColumn, stringColumn]);

    const { clearFilters, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    setFilter("status", { operator: "equals", value: ["active"] });
    clearFilters();

    const lastCall = replaceCalls[replaceCalls.length - 1];
    expect(lastCall?.query?.[MG_FILTERS_PARAM]).toBeUndefined();
  });

  it("visibleFilterIds watcher does not write empty mg_filters when all visible filters removed", async () => {
    const { replaceCalls } = makeUrlSync({});
    const columns = ref<IColumn[]>([ontologyColumn]);

    const { toggleFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    toggleFilter("status");
    await nextTick();

    toggleFilter("status");
    await nextTick();

    const lastCall = replaceCalls[replaceCalls.length - 1];
    const mgFilters = lastCall?.query?.[MG_FILTERS_PARAM];
    expect(mgFilters === undefined || mgFilters === null).toBe(true);
  });
});

describe("useFilters — H1 regression: mg_filters survives setFilter after customise", () => {
  it("updateUrl includes mg_filters immediately when userHasCustomized and no mg_filters in URL yet (regression: H1)", async () => {
    const { replaceCalls } = makeUrlSync({});
    const columns = ref<IColumn[]>([ontologyColumn, stringColumn]);

    const { toggleFilter, setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    toggleFilter("name");
    const callsBeforeFlush = replaceCalls.length;
    setFilter("name", { operator: "like", value: ["test"] });

    const setFilterCall = replaceCalls[callsBeforeFlush];
    expect(setFilterCall?.query?.[MG_FILTERS_PARAM]).toBeDefined();
  });
});

describe("useFilters — delta counts (overlap groupBy calls)", () => {
  const ageGroupRows = [
    {
      _count: 8,
      ageGroup: {
        name: "Adolescent",
        label: "Adolescent",
        parent: null,
      },
    },
    {
      _count: 6,
      ageGroup: {
        name: "Adult",
        label: "Adult",
        parent: null,
      },
    },
  ];

  beforeEach(async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );
    vi.mocked(fetchGraphql).mockClear();
    vi.mocked(fetchGraphql).mockResolvedValue({
      Patient_groupBy: ageGroupRows,
    });
  });

  it("fires TWO groupBy calls for ONTOLOGY_ARRAY when facet has a selection (overlap fetch)", async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );

    const ageGroupColumn: IColumn = {
      id: "ageGroup",
      label: "Age Group",
      columnType: "ONTOLOGY_ARRAY",
    } as unknown as IColumn;

    const columns = ref<IColumn[]>([ageGroupColumn]);
    const { setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "Patient",
      debounceMs: 300,
    });

    await flushPromises();
    const callsAfterBase = vi
      .mocked(fetchGraphql)
      .mock.calls.filter(
        ([_s, q]: [string, string]) =>
          typeof q === "string" && q.includes("_groupBy")
      ).length;
    expect(callsAfterBase).toBe(1);

    setFilter("ageGroup", { operator: "equals", value: ["Adolescent"] });

    await new Promise((resolve) => setTimeout(resolve, 400));
    await flushPromises();

    const totalGroupByCalls = vi
      .mocked(fetchGraphql)
      .mock.calls.filter(
        ([_s, q]: [string, string]) =>
          typeof q === "string" && q.includes("_groupBy")
      ).length;
    expect(totalGroupByCalls).toBeGreaterThanOrEqual(3);
  });

  it("fires ONE groupBy call when facet has no selection (no overlap fetch)", async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );

    const ageGroupColumn: IColumn = {
      id: "ageGroup",
      label: "Age Group",
      columnType: "ONTOLOGY_ARRAY",
    } as unknown as IColumn;

    const columns = ref<IColumn[]>([ageGroupColumn]);
    useFilters(columns, {
      schemaId: "test",
      tableId: "Patient",
      debounceMs: 300,
    });

    await flushPromises();

    const groupByCalls = vi
      .mocked(fetchGraphql)
      .mock.calls.filter(
        ([_s, q]: [string, string]) =>
          typeof q === "string" && q.includes("_groupBy")
      );
    expect(groupByCalls.length).toBe(1);
  });
});

describe("useFilters — H4: Picker adds filters in selection order", () => {
  it("H4: filters added via Picker preserve selection order", () => {
    const columns = ref<IColumn[]>([
      { id: "alpha", label: "Alpha", columnType: "INT" } as IColumn,
      { id: "beta", label: "Beta", columnType: "INT" } as IColumn,
      { id: "gamma", label: "Gamma", columnType: "INT" } as IColumn,
    ]);
    const { visibleFilterIds, toggleFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: [],
    });

    expect(visibleFilterIds.value).toEqual([]);

    toggleFilter("alpha");
    toggleFilter("beta");
    toggleFilter("gamma");

    expect(visibleFilterIds.value).toEqual(["alpha", "beta", "gamma"]);
  });
});

describe("useFilters — async columns: count fetch fires when columns load after init", () => {
  it("fetches counts for default columns when columns load asynchronously after init", async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );

    vi.mocked(fetchGraphql).mockClear();

    const ontologyCol: IColumn = {
      id: "status",
      label: "Status",
      columnType: "ONTOLOGY",
    } as IColumn;

    vi.mocked(fetchGraphql).mockResolvedValue({
      Resources_groupBy: [
        {
          _count: 3,
          status: { name: "active", label: "Active", parent: null },
        },
      ],
    });

    const rawColumns = ref<IColumn[]>([]);
    useFilters(rawColumns, {
      schemaId: "catalogue-demo",
      tableId: "Resources",
    });

    await flushPromises();

    const callsBefore = vi
      .mocked(fetchGraphql)
      .mock.calls.filter(
        ([_s, q]: [string, string]) =>
          typeof q === "string" && q.includes("_groupBy")
      ).length;
    expect(callsBefore).toBe(0);

    rawColumns.value = [ontologyCol];
    await flushPromises();

    const callsAfter = vi
      .mocked(fetchGraphql)
      .mock.calls.filter(
        ([_s, q]: [string, string]) =>
          typeof q === "string" && q.includes("_groupBy")
      ).length;
    expect(callsAfter).toBeGreaterThan(0);
  });
});

describe("useFilters — URL-load cross-filter refetch", () => {
  it("triggers cross-filter refetch on URL-load when filterStates pre-populated", async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );

    vi.mocked(fetchGraphql).mockClear();

    vi.mocked(fetchGraphql).mockResolvedValue({
      Resources_groupBy: [
        {
          _count: 2,
          continents: { name: "Oceania", label: "Oceania", parent: null },
        },
      ],
    });

    makeUrlSync({
      [MG_FILTERS_PARAM]: "continents,countries",
      "continents.0": "Oceania",
    });

    const continentsColumn: IColumn = {
      id: "continents",
      label: "Continents",
      columnType: "ONTOLOGY",
    } as IColumn;

    const countriesColumn: IColumn = {
      id: "countries",
      label: "Countries",
      columnType: "ONTOLOGY",
    } as IColumn;

    const rawColumns = ref<IColumn[]>([]);
    useFilters(rawColumns, {
      schemaId: "catalogue-demo",
      tableId: "Resources",
      urlSync: true,
      debounceMs: 0,
    });

    await flushPromises();

    const callsBeforeColumns = vi
      .mocked(fetchGraphql)
      .mock.calls.filter(
        ([_s, q]: [string, string]) =>
          typeof q === "string" && q.includes("_groupBy")
      ).length;
    expect(callsBeforeColumns).toBe(0);

    rawColumns.value = [continentsColumn, countriesColumn];
    await flushPromises();
    await new Promise((resolve) => setTimeout(resolve, 50));
    await flushPromises();

    const groupByCalls = vi
      .mocked(fetchGraphql)
      .mock.calls.filter(
        ([_s, q]: [string, string]) =>
          typeof q === "string" && q.includes("_groupBy")
      );

    // 2 columns × 1 base call each = 2 base calls
    // cross-filter refetch triggers 2 more calls (one per column, useBase=false)
    // total should be > 2 (i.e., cross-filter calls happened)
    expect(groupByCalls.length).toBeGreaterThan(2);
  });
});

describe("useFilters — H5 regression: resetFilters re-applies count>0 pruning", () => {
  it("resetFilters re-applies count>0 pruning to visibleFilterIds (regression: H5 visual)", async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );

    const zeroCountColumn: IColumn = {
      id: "registry",
      label: "Registry",
      columnType: "ONTOLOGY",
    } as IColumn;

    const nonZeroColumn: IColumn = {
      id: "status",
      label: "Status",
      columnType: "ONTOLOGY",
    } as IColumn;

    vi.mocked(fetchGraphql).mockImplementation(
      (_schema: string, query: string) => {
        if (typeof query === "string" && query.includes("registry")) {
          return Promise.resolve({ Patient_groupBy: [] });
        }
        return Promise.resolve({
          Patient_groupBy: [
            {
              _count: 5,
              status: { name: "active", label: "Active", parent: null },
            },
          ],
        });
      }
    );

    const columns = ref<IColumn[]>([zeroCountColumn, nonZeroColumn]);
    const { visibleFilterIds, toggleFilter, resetFilters } = useFilters(
      columns,
      {
        schemaId: "test",
        tableId: "Patient",
        defaultFilters: ["registry", "status"],
      }
    );

    await flushPromises();

    expect(visibleFilterIds.value).not.toContain("registry");
    expect(visibleFilterIds.value).toContain("status");

    toggleFilter("registry");
    expect(visibleFilterIds.value).toContain("registry");

    resetFilters();
    await flushPromises();

    expect(visibleFilterIds.value).not.toContain("registry");
    expect(visibleFilterIds.value).toContain("status");
  });
});

describe("useFilters — reference stability / no-redundant-navigation loop guard", () => {
  it("filterStates returns the same Map reference after router.replace with identical query params", async () => {
    const { mockQuery } = makeUrlSync({ status: "active" });
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { filterStates } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    const refBefore = filterStates.value;

    Object.assign(mockQuery, { status: "active" });
    await nextTick();

    const refAfter = filterStates.value;

    expect(refBefore).toBe(refAfter);
  });

  it("filterStates ref stays stable when a non-filter query param (page) is added", async () => {
    const { mockQuery } = makeUrlSync({ status: "active" });
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { filterStates } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    const refBefore = filterStates.value;

    Object.assign(mockQuery, { page: "2" });
    await nextTick();

    expect(filterStates.value).toBe(refBefore);
  });

  it("gqlFilter ref stays stable when a non-filter query param (page) is added", async () => {
    const { mockQuery } = makeUrlSync({ status: "active" });
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { gqlFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    const refBefore = gqlFilter.value;

    Object.assign(mockQuery, { page: "2" });
    await nextTick();

    expect(gqlFilter.value).toBe(refBefore);
  });

  it("setting the same filter value a second time does not emit an additional router.replace", async () => {
    const { replaceCalls } = makeUrlSync({});
    const columns = ref<IColumn[]>([ontologyColumn]);
    const { setFilter } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      urlSync: true,
    });

    setFilter("status", { operator: "equals", value: ["active"] });
    await nextTick();
    const callsAfterFirst = replaceCalls.length;

    setFilter("status", { operator: "equals", value: ["active"] });
    await nextTick();

    expect(replaceCalls.length).toBe(callsAfterFirst);
  });
});

describe("preserveExternalQueryParams", () => {
  const cols: IColumn[] = [
    { id: "status", label: "Status", columnType: "ONTOLOGY" },
    { id: "country", label: "Country", columnType: "ONTOLOGY" },
  ];

  it("drops keys matching a column id directly", () => {
    const result = preserveExternalQueryParams({ status: "active" }, cols);
    expect(result["status"]).toBeUndefined();
  });

  it("drops keys whose first dotted segment matches a column id (nested)", () => {
    const result = preserveExternalQueryParams({ "country.name": "NL" }, cols);
    expect(result["country.name"]).toBeUndefined();
  });

  it("drops the _search param key", () => {
    const result = preserveExternalQueryParams(
      { [SEARCH_PARAM]: "diabetes" },
      cols
    );
    expect(result[SEARCH_PARAM]).toBeUndefined();
  });

  it("keeps table settings and drops a filter on a column named like a setting", () => {
    const result = preserveExternalQueryParams(
      { _columns: "status,country", _page: "2", columns: "status" },
      [...cols, { id: "columns", label: "Columns", columnType: "STRING" }]
    );
    expect(result["_columns"]).toBe("status,country");
    expect(result["_page"]).toBe("2");
    expect(result["columns"]).toBeUndefined();
  });

  it("passes through unrelated external query keys", () => {
    const result = preserveExternalQueryParams(
      { page: "3", arbitrary: "value" },
      cols
    );
    expect(result["page"]).toBe("3");
    expect(result["arbitrary"]).toBe("value");
  });

  it("passes through external keys while dropping column keys in the same query", () => {
    const result = preserveExternalQueryParams(
      { page: "2", status: "active", sort: "name" },
      cols
    );
    expect(result["page"]).toBe("2");
    expect(result["sort"]).toBe("name");
    expect(result["status"]).toBeUndefined();
  });
});

describe("useFilters — reactive schemaId/tableId reset", () => {
  it("resets filterStates, userHasCustomized and visibleFilterIds when schemaId ref changes", async () => {
    const schemaId = ref("schemaA");
    const tableId = ref("tableA");
    const columns = ref([ontologyColumn, intColumn, stringColumn]);

    const { filterStates, visibleFilterIds, toggleFilter, setFilter } =
      useFilters(columns, { schemaId, tableId });

    toggleFilter("age");
    setFilter("status", { operator: "equals", value: ["active"] });
    expect(filterStates.value.size).toBeGreaterThan(0);
    expect(visibleFilterIds.value).toContain("age");

    schemaId.value = "schemaB";
    await nextTick();
    await nextTick();

    expect(filterStates.value.size).toBe(0);
    expect(visibleFilterIds.value).not.toContain("age");
    expect(visibleFilterIds.value).toEqual(expect.arrayContaining(["status"]));
  });

  it("resets when tableId ref changes", async () => {
    const schemaId = ref("schemaA");
    const tableId = ref("tableA");
    const columns = ref([ontologyColumn, intColumn]);

    const { filterStates, setFilter } = useFilters(columns, {
      schemaId,
      tableId,
    });

    setFilter("status", { operator: "equals", value: ["active"] });
    expect(filterStates.value.size).toBe(1);

    tableId.value = "tableB";
    await nextTick();
    await nextTick();

    expect(filterStates.value.size).toBe(0);
  });

  it("plain string schemaId/tableId still works without reset machinery interfering", () => {
    const columns = ref([ontologyColumn, intColumn]);
    const { filterStates, setFilter, visibleFilterIds } = useFilters(columns, {
      schemaId: "static-schema",
      tableId: "static-table",
    });

    setFilter("status", { operator: "equals", value: ["active"] });
    expect(filterStates.value.size).toBe(1);
    expect(visibleFilterIds.value).toContain("status");
  });
});

describe("useFilters — count error surfacing", () => {
  it("hasCountError is true after fetch rejects with non-Abort error, then false after successful refetch", async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );

    vi.mocked(fetchGraphql).mockRejectedValue(new Error("network failure"));

    const columns = ref<IColumn[]>([ontologyColumn]);
    const { hasCountError } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
    });

    await flushPromises();

    expect(hasCountError("status").value).toBe(true);

    vi.mocked(fetchGraphql).mockResolvedValue({ status_groupBy: [] });
    columns.value = [...columns.value];
    await flushPromises();

    expect(hasCountError("status").value).toBe(false);
  });
});

describe("useFilters — one failed count", () => {
  it("marks only that filter as failed and still shows the counts of the others", async () => {
    const { default: fetchGraphql } = await import(
      "../../../app/composables/fetchGraphql"
    );
    vi.mocked(fetchGraphql).mockImplementation((_schema, query: string) =>
      query.includes("broken")
        ? Promise.reject(new Error("refused"))
        : Promise.resolve({
            table1_groupBy: [{ _count: 2, status: { name: "active" } }],
          })
    );
    const columns = ref<IColumn[]>([
      ontologyColumn,
      { id: "broken", label: "Broken", columnType: "ONTOLOGY" } as IColumn,
    ]);
    const { hasCountError, getCountedOptions } = useFilters(columns, {
      schemaId: "test",
      tableId: "table1",
      defaultFilters: ["status", "broken"],
    });

    await flushPromises();

    expect(hasCountError("broken").value).toBe(true);
    expect(hasCountError("status").value).toBe(false);
    expect(getCountedOptions("status").value).toMatchObject([
      { name: "active", count: 2 },
    ]);
  });
});
