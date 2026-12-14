import { mockNuxtImport } from "@nuxt/test-utils/runtime";
import { describe, it, expect, vi } from "vitest";
import { reactive, ref } from "vue";
import { flushPromises } from "@vue/test-utils";
import type { ColumnMetadata } from "../../../../metadata-utils/src/types";

vi.mock("../../../app/composables/fetchGraphql", () => ({
  default: vi.fn(),
}));
vi.mock("../../../app/composables/fetchTableData", () => ({
  getColumnIds: vi.fn().mockResolvedValue(" name"),
}));
vi.mock("../../../app/composables/fetchTableMetadata", () => ({
  default: vi.fn().mockResolvedValue({ columns: [] }),
}));

const mockSetup = vi.hoisted(() => ({
  query: {} as Record<string, string>,
}));

mockNuxtImport("useRoute", () => () => ({
  query: reactive(mockSetup.query),
}));
mockNuxtImport("useRouter", () => () => ({
  replace: vi.fn(),
  beforeEach: vi.fn(),
  beforeResolve: vi.fn(),
  afterEach: vi.fn(),
  options: {},
}));

import fetchGraphql from "../../../app/composables/fetchGraphql";
import { useFilters } from "../../../app/composables/useFilters";

function mockCounts() {
  vi.mocked(fetchGraphql).mockImplementation(async (_s, query) =>
    query.includes("yes:")
      ? { yes: { count: 3 }, no: { count: 2 }, empty: { count: 0 } }
      : {}
  );
}

function setup(
  columnType: "BOOL" | "BOOL_ARRAY",
  query: Record<string, string>,
  defaultFilters?: string[]
) {
  mockSetup.query = query;
  mockCounts();
  const columns = ref<ColumnMetadata[]>([
    { id: "name", label: "Name", columnType: "STRING" } as ColumnMetadata,
    { id: "complete", label: "Complete", columnType } as ColumnMetadata,
  ]);
  return useFilters(columns, {
    schemaId: "pet store",
    tableId: "Order",
    urlSync: true,
    debounceMs: 0,
    defaultFilters,
  });
}

const yesNo = [
  ["true", 3],
  ["false", 2],
  ["_null_", 0],
];

describe("a countable column that becomes visible after load", () => {
  it.each(["BOOL", "BOOL_ARRAY"] as const)(
    "%s toggled visible with no filter set gets Yes and No options",
    async (columnType) => {
      const filters = setup(columnType, {});
      await flushPromises();
      expect(filters.visibleFilterIds.value).not.toContain("complete");

      filters.toggleFilter("complete");
      await flushPromises();

      expect(
        filters
          .getCountedOptions("complete")
          .value.map((o) => [o.name, o.count])
      ).toEqual(yesNo);
    }
  );

  it.each(["BOOL", "BOOL_ARRAY"] as const)(
    "%s restored by resetFilters after a custom URL selection gets Yes and No options",
    async (columnType) => {
      const filters = setup(columnType, { mg_filters: "name" }, ["complete"]);
      await flushPromises();
      expect(filters.visibleFilterIds.value).toEqual(["name"]);

      filters.resetFilters();
      await flushPromises();

      expect(filters.visibleFilterIds.value).toContain("complete");
      expect(
        filters
          .getCountedOptions("complete")
          .value.map((o) => [o.name, o.count])
      ).toEqual(yesNo);
    }
  );
});
