import { describe, it, expect } from "vitest";
import { mount } from "@vue/test-utils";
import SearchBar from "../../../../app/components/variableGrid/SearchBar.vue";

function mountBar(search = "") {
  return mount(SearchBar, { props: { id: "bar", search, exact: false } });
}

describe("SearchBar", () => {
  it("shows the exact toggle only once a term is typed", async () => {
    const wrapper = mountBar();
    expect(wrapper.text()).not.toContain("Exact match");
    await wrapper.setProps({ search: "bmi" });
    expect(wrapper.text()).toContain("Exact match");
  });

  it("emits the typed term", async () => {
    const wrapper = mountBar();
    await wrapper.find('input[type="search"]').setValue("bmi");
    expect(wrapper.emitted("update:search")).toEqual([["bmi"]]);
  });

  it("emits the exact toggle", async () => {
    const wrapper = mountBar("bmi");
    await wrapper.find('input[type="checkbox"]').setValue(true);
    expect(wrapper.emitted("update:exact")).toEqual([[true]]);
  });

  it.each([
    ["", false],
    ["b", true],
    ["bm", true],
    [" bm ", true],
    ["bmi", false],
  ])("shows the minimum length hint for %j: %s", (search, shown) => {
    const hint = mountBar(search).find("[data-search-hint]");
    expect(hint.exists()).toBe(shown);
    if (shown) expect(hint.text()).toBe("Type at least 3 characters");
  });
});
