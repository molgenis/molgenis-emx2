import { mockNuxtImport } from "@nuxt/test-utils/runtime";
import { beforeEach, describe, it, expect, vi } from "vitest";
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

const TERM_COUNT = 300;

function manyTerms(prefix: string, count: number) {
  return Array.from({ length: TERM_COUNT }, (_, index) => ({
    name: `${prefix}${index}`,
    label: null,
    parent: index === 0 ? null : `${prefix}${Math.floor((index - 1) / 2)}`,
    count,
  }));
}

function facetResponse(query: string, count = 1) {
  const facets = [...query.matchAll(/(f\d+): \w+_facet\(path: \["(.+?)"\]/g)];
  return Object.fromEntries(
    facets.map(([, alias, path]) => [alias, manyTerms(path!, count)])
  );
}

function setup(columnCount: number, defaultCollapsed: string[] = []) {
  const ids = ["tags", "kind", "color"].slice(0, columnCount);
  const columns = ref<IColumn[]>(
    ids.map(
      (id) => ({ id, label: id, columnType: "ONTOLOGY_ARRAY" } as IColumn)
    )
  );
  return useFilters(columns, {
    schemaId: "pet store",
    tableId: "Pet",
    debounceMs: 0,
    defaultFilters: ids,
    defaultCollapsed,
  });
}

function sentQueries(): string[] {
  return vi.mocked(fetchGraphql).mock.calls.map(([, query]) => query);
}

async function settle() {
  await new Promise((resolve) => setTimeout(resolve, 10));
  await flushPromises();
}

const selectTag = { operator: "equals" as const, value: ["tags1"] };

describe("number of requests to count filter options", () => {
  beforeEach(() => {
    vi.mocked(fetchGraphql).mockReset();
    vi.mocked(fetchGraphql).mockImplementation(async (_schema, query) =>
      facetResponse(query)
    );
    sessionStorage.clear();
  });

  it("is one for all expanded filters, however many options they have", async () => {
    const filters = setup(3);
    await settle();

    expect(sentQueries()).toHaveLength(1);
    expect(sentQueries()[0]!.match(/_facet/g)).toHaveLength(3);
    expect(filters.getCountedOptions("tags").value[0]!.children).toHaveLength(
      2
    );
  });

  it("is one for a change, that leaves out the filter that was changed", async () => {
    const filters = setup(3);
    await settle();
    vi.mocked(fetchGraphql).mockClear();

    filters.setFilter("tags", selectTag);
    await settle();

    expect(sentQueries()).toHaveLength(1);
    expect(sentQueries()[0]).not.toContain('path: ["tags"]');
    expect(sentQueries()[0]).toContain('path: ["kind"]');
    expect(sentQueries()[0]).toContain('path: ["color"]');
  });

  it("does not count a collapsed filter until it is expanded", async () => {
    const filters = setup(2, ["kind"]);
    await settle();
    expect(sentQueries()).toHaveLength(1);
    expect(sentQueries()[0]).not.toContain("kind");

    filters.toggleCollapse("kind");
    await settle();
    expect(sentQueries()).toHaveLength(2);
    expect(sentQueries()[1]).toContain('path: ["kind"]');

    filters.toggleCollapse("kind");
    filters.toggleCollapse("kind");
    await settle();
    expect(sentQueries()).toHaveLength(2);
  });

  it("updates a filter that was collapsed during a change when it is expanded", async () => {
    const filters = setup(2);
    await settle();
    filters.toggleCollapse("kind");
    filters.setFilter("tags", selectTag);
    await settle();
    expect(sentQueries()).toHaveLength(1);

    filters.toggleCollapse("kind");
    await settle();
    expect(sentQueries()).toHaveLength(2);
    expect(sentQueries()[1]).toContain("tags1");
  });

  it("ignores counts for a change that was undone", async () => {
    const filters = setup(2);
    await settle();

    let answerSlowRequest = () => {};
    vi.mocked(fetchGraphql).mockImplementationOnce(
      (_schema, query) =>
        new Promise((resolve) => {
          answerSlowRequest = () => resolve(facetResponse(query, 99));
        })
    );
    filters.setFilter("tags", selectTag);
    await settle();
    filters.removeFilter("tags");
    await settle();
    answerSlowRequest();
    await settle();

    expect(filters.getCountedOptions("kind").value[0]!.count).toBe(1);
  });
});
