import { mockNuxtImport } from "@nuxt/test-utils/runtime";
import { describe, it, expect, vi } from "vitest";
import { reactive, ref } from "vue";
import { flushPromises } from "@vue/test-utils";
import type { IColumn } from "../../../../metadata-utils/src/types";

vi.mock("../../../app/composables/fetchGraphql", () => ({
  default: vi.fn(),
}));

mockNuxtImport("useRoute", () => () => ({ query: reactive({}) }));
mockNuxtImport("useRouter", () => () => ({
  replace: vi.fn(),
  beforeEach: vi.fn(),
  beforeResolve: vi.fn(),
  afterEach: vi.fn(),
  options: {},
}));

import fetchGraphql from "../../../app/composables/fetchGraphql";
import { useFilters } from "../../../app/composables/useFilters";

const groupByResult = {
  Pet_groupBy: [
    { _count: 3, species: "cat" },
    { _count: 4, color: "red" },
  ],
};

function pendingUntilAborted(signal?: AbortSignal) {
  return new Promise((_resolve, reject) =>
    signal?.addEventListener("abort", () =>
      reject(new DOMException("aborted", "AbortError"))
    )
  );
}

function useSpeciesAndColorFilters() {
  const columns = ref<IColumn[]>([
    { id: "species", label: "Species", columnType: "SELECT" } as IColumn,
    { id: "color", label: "Color", columnType: "SELECT" } as IColumn,
  ]);
  return useFilters(columns, {
    schemaId: "pet store",
    tableId: "Pet",
    debounceMs: 0,
    defaultFilters: ["species", "color"],
  });
}

describe("a count request that is replaced by a newer one", () => {
  it("does not show the options of a filter as empty", async () => {
    vi.mocked(fetchGraphql).mockResolvedValue(groupByResult);
    const filters = useSpeciesAndColorFilters();
    await flushPromises();

    vi.mocked(fetchGraphql).mockImplementation((_schema, _query, _vars, opts) =>
      pendingUntilAborted(opts?.signal)
    );
    filters.setFilter("species", { operator: "equals", value: ["cat"] });
    await flushPromises();
    filters.setFilter("species", { operator: "equals", value: ["dog"] });
    await flushPromises();

    expect(filters.getCountedOptions("color").value).toMatchObject([
      { name: "red", count: 4 },
    ]);
  });

  it("does not remove a filter whose first counts were loading", async () => {
    vi.mocked(fetchGraphql).mockImplementation((_schema, query, _vars, opts) =>
      query.includes("color")
        ? pendingUntilAborted(opts?.signal)
        : Promise.resolve(groupByResult)
    );
    const filters = useSpeciesAndColorFilters();
    await flushPromises();

    filters.setFilter("species", { operator: "equals", value: ["cat"] });
    await flushPromises();

    expect(filters.visibleFilterIds.value).toEqual(["species", "color"]);
  });
});
