import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import { nextTick, ref } from "vue";
import TableInteractive from "../../../../app/components/table/TableInteractive.vue";
import type { UseFilters } from "../../../../types/filters";

function mockFilters(
  visibleFilterIds: string[],
  userHasCustomized = ref(false)
): UseFilters {
  return {
    visibleFilterIds: ref(visibleFilterIds),
    userHasCustomized,
    activeFilters: ref([]),
    searchValue: ref(""),
    columns: ref([]),
  } as unknown as UseFilters;
}

function mountTable(filters: UseFilters) {
  return mount(TableInteractive, {
    props: {
      features: { showFilters: true },
      filters,
      permissions: {
        canUpdate: false,
        canInsert: false,
        canDelete: false,
        canModifySelection: false,
        isRowLevel: false,
      },
      rows: [],
      rowCount: 0,
      settings: {
        page: 1,
        pageSize: 10,
        orderby: { column: "", direction: "ASC" },
      },
      tableMetadata: {
        id: "Pet",
        schemaId: "pet store",
        name: "Pet",
        label: "Pet",
        tableType: "DATA",
        columns: [],
      },
    },
    global: { stubs: { FilterSidebarContent: true } },
  });
}

function filterToggle(wrapper: ReturnType<typeof mountTable>) {
  return wrapper.find('button[aria-controls="filter-sidebar-content"]');
}

describe("table/TableInteractive.vue filter sidebar", () => {
  it("starts open when there are filters to show", () => {
    const wrapper = mountTable(mockFilters(["species"]));

    expect(filterToggle(wrapper).attributes("aria-expanded")).toBe("true");
  });

  it("starts collapsed when there are no filters to show", () => {
    const wrapper = mountTable(mockFilters([]));

    expect(filterToggle(wrapper).attributes("aria-expanded")).toBe("false");
  });

  it("opens on request when there are no filters to show", async () => {
    const wrapper = mountTable(mockFilters([]));

    await filterToggle(wrapper).trigger("click");

    expect(filterToggle(wrapper).attributes("aria-expanded")).toBe("true");
  });

  it("collapses when the filters turn out to be empty while loading", async () => {
    const filters = mockFilters(["species"]);
    const wrapper = mountTable(filters);

    filters.visibleFilterIds.value = [];
    await nextTick();

    expect(filterToggle(wrapper).attributes("aria-expanded")).toBe("false");
  });

  it("stays open when the user removes all filters", async () => {
    const userHasCustomized = ref(false);
    const filters = mockFilters(["species"], userHasCustomized);
    const wrapper = mountTable(filters);

    userHasCustomized.value = true;
    filters.visibleFilterIds.value = [];
    await nextTick();

    expect(filterToggle(wrapper).attributes("aria-expanded")).toBe("true");
  });
});
