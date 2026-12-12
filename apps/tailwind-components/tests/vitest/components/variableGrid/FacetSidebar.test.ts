import { describe, it, expect, beforeEach } from "vitest";
import { mount, type VueWrapper } from "@vue/test-utils";
import FacetSidebar from "../../../../app/components/variableGrid/FacetSidebar.vue";
import type { IFacetSelection } from "../../../../types/variableGrid";

const empty: IFacetSelection = { sex: [], subpopulations: [] };

function mountSidebar(facets: IFacetSelection = empty) {
  return mount(FacetSidebar, {
    props: {
      id: "facets",
      collapsed: false,
      facets,
      selectedEvents: ["1A", "2A"],
      hideWithoutData: true,
      sexOptions: [
        { name: "female", label: "Female", ontologyTermURI: "https://x/f" },
        { name: "male", label: "Male" },
      ],
      subpopulationOptions: [{ name: "DEEP" }, { name: "UGLI" }],
      ageGroupOptions: [{ name: "18-29" }, { name: "30-39" }],
      ageGroupEvents: ["1A", "2A"],
      collectionEvents: [{ name: "1A" }, { name: "2A" }, { name: "3A" }],
    },
  });
}

function lastFacets(wrapper: VueWrapper): IFacetSelection {
  const events = wrapper.emitted("update:facets") ?? [];
  return events[events.length - 1]?.[0] as IFacetSelection;
}

async function tick(wrapper: VueWrapper, group: string, option: string) {
  const fieldset = wrapper
    .findAll("fieldset")
    .find((f) => f.find("legend").text() === group);
  const label = fieldset
    ?.findAll("label")
    .find((l) => l.text().startsWith(option));
  const input = label!.find("input");
  await input.setValue(!(input.element as HTMLInputElement).checked);
}

describe("FacetSidebar", () => {
  let wrapper: VueWrapper;
  beforeEach(() => {
    wrapper = mountSidebar();
  });

  it.each([
    ["Sex", "Female", { sex: ["female"], subpopulations: [] }],
    ["Subpopulation", "UGLI", { sex: [], subpopulations: ["UGLI"] }],
  ])("emits the facet selection for %s", async (group, option, expected) => {
    await tick(wrapper, group, option);
    expect(lastFacets(wrapper)).toEqual(expected);
  });

  it("emits the age group with the collection event it refers to", async () => {
    await wrapper.find("select").setValue("2A");
    await tick(wrapper, "Age group", "30-39");
    expect(lastFacets(wrapper).ageGroup).toEqual({
      groups: ["30-39"],
      at: "2A",
    });
  });

  it("moves a chosen age group to another collection event", async () => {
    const chosen = mountSidebar({
      ...empty,
      ageGroup: { groups: ["18-29"], at: "1A" },
    });
    await chosen.find("select").setValue("2A");
    expect(lastFacets(chosen).ageGroup).toEqual({
      groups: ["18-29"],
      at: "2A",
    });
  });

  it("drops the age group when no group is left", async () => {
    const chosen = mountSidebar({
      ...empty,
      ageGroup: { groups: ["18-29"], at: "1A" },
    });
    await tick(chosen, "Age group", "18-29");
    expect(lastFacets(chosen).ageGroup).toBeUndefined();
  });

  it("links an option to its ontology term in a new tab", () => {
    const link = wrapper.find('a[href="https://x/f"]');
    expect(link.attributes("target")).toBe("_blank");
    expect(link.text()).toContain("More about Female");
  });

  it("emits the collection events left after unticking one", async () => {
    await tick(wrapper, "Collection events", "2A");
    expect(wrapper.emitted("update:selectedEvents")?.at(-1)).toEqual([["1A"]]);
  });

  it("emits the hide-without-data toggle", async () => {
    const label = wrapper
      .findAll("label")
      .find((l) => l.text().startsWith("Hide variables without data"));
    await label?.find("input").setValue(false);
    expect(wrapper.emitted("update:hideWithoutData")?.at(-1)).toEqual([false]);
  });
});
