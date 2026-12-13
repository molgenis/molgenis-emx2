import { describe, it, expect } from "vitest";
import { useFacetFilters } from "../../../../app/composables/variableGrid/useFacetFilters";

const config = {
  sex: [
    { name: "female", label: "Female", ontologyTermURI: "https://x/f" },
    { name: "male", label: "Male" },
  ],
  subpopulations: [{ name: "DEEP" }, { name: "UGLI" }],
  ageGroups: [{ name: "18-29" }, { name: "30-39" }],
  collectionEvents: ["1A", "2A", "3A"],
  ageGroupEvents: ["1A", "2A"],
};

function equals(...value: string[]) {
  return { operator: "equals", value } as const;
}

describe("useFacetFilters", () => {
  it("starts with no facet chosen and every collection event selected", () => {
    const { facets, selectedEvents } = useFacetFilters(config);
    expect(facets.value).toEqual({ sex: [], subpopulations: [] });
    expect(selectedEvents.value).toEqual(["1A", "2A", "3A"]);
  });

  it("maps the sex and subpopulation columns to the facet selection", () => {
    const { filters, facets } = useFacetFilters(config);
    filters.setFilter("sex", equals("male"));
    filters.setFilter("subpopulations", equals("UGLI", "DEEP"));
    expect(facets.value).toEqual({
      sex: ["male"],
      subpopulations: ["DEEP", "UGLI"],
    });
  });

  it("lists the applied filters by label, events only when narrowed", () => {
    const { filters, applied } = useFacetFilters(config);
    expect(applied.value).toEqual([]);
    filters.setFilter("sex", equals("female"));
    filters.setFilter("ageGroup", equals("30-39"));
    filters.setFilter("collectionEvents", equals("2A"));
    expect(applied.value).toEqual([
      { label: "Sex", values: ["Female"] },
      { label: "Age group at 1A", values: ["30-39"] },
      { label: "Collection events", values: ["2A"] },
    ]);
  });

  it("keeps the order of the options when an event is ticked again", () => {
    const { filters, selectedEvents } = useFacetFilters(config);
    filters.setFilter("collectionEvents", equals("2A", "3A", "1A"));
    expect(selectedEvents.value).toEqual(["1A", "2A", "3A"]);
  });

  it("selects no collection event when the picker is cleared", () => {
    const { filters, selectedEvents } = useFacetFilters(config);
    filters.removeFilter("collectionEvents");
    expect(selectedEvents.value).toEqual([]);
  });

  it("refers the age group to the chosen collection event", () => {
    const { filters, facets, ageAt } = useFacetFilters(config);
    filters.setFilter("ageGroup", equals("30-39"));
    expect(facets.value.ageGroup).toEqual({ groups: ["30-39"], at: "1A" });
    ageAt.value = "2A";
    expect(facets.value.ageGroup).toEqual({ groups: ["30-39"], at: "2A" });
  });

  it("has no age group while no group is chosen, whatever the event", () => {
    const { facets, ageAt } = useFacetFilters(config);
    ageAt.value = "2A";
    expect(facets.value.ageGroup).toBeUndefined();
  });

  it("offers an option with its info link and no count", () => {
    const { filters } = useFacetFilters(config);
    expect(filters.getCountedOptions("sex").value[0]).toEqual({
      name: "female",
      label: "Female",
      count: 0,
      uri: "https://x/f",
    });
  });

  it("shows the age group column only when it can refer to an event", () => {
    const { filters } = useFacetFilters({ ...config, ageGroupEvents: [] });
    expect(filters.visibleColumns.value.map((c) => c.id)).toEqual([
      "sex",
      "subpopulations",
      "collectionEvents",
    ]);
  });

  it("collapses and expands a column", () => {
    const { filters } = useFacetFilters(config);
    filters.toggleCollapse("sex");
    expect(filters.isCollapsed("sex")).toBe(true);
    filters.toggleCollapse("sex");
    expect(filters.isCollapsed("sex")).toBe(false);
  });
});
