import { describe, it, expect } from "vitest";
import { mount } from "@vue/test-utils";
import SearchBar from "../../../../app/components/variableGrid/SearchBar.vue";

function mountBar(props: {
  search?: string;
  found?: number;
  collectionEventCount?: number;
}) {
  return mount(SearchBar, {
    props: {
      id: "bar",
      search: props.search ?? "",
      exact: false,
      found: props.found ?? 12,
      collectionEventCount: props.collectionEventCount ?? 3,
    },
  });
}

describe("SearchBar", () => {
  it("shows the exact toggle only once a term is typed", async () => {
    const wrapper = mountBar({});
    expect(wrapper.text()).not.toContain("Exact match");
    await wrapper.setProps({ search: "bmi" });
    expect(wrapper.text()).toContain("Exact match");
  });

  it("emits the typed term", async () => {
    const wrapper = mountBar({});
    await wrapper.find('input[type="search"]').setValue("bmi");
    expect(wrapper.emitted("update:search")).toEqual([["bmi"]]);
  });

  it("emits the exact toggle", async () => {
    const wrapper = mountBar({ search: "bmi" });
    await wrapper.find('input[type="checkbox"]').setValue(true);
    expect(wrapper.emitted("update:exact")).toEqual([[true]]);
  });

  it.each([
    [{ found: 12 }, "12 variables found"],
    [{ found: 1 }, "1 variable found"],
    [{ found: 0 }, "No variables found. Change the search, topic or filters."],
    [
      { found: 0, collectionEventCount: 0 },
      "Select at least one collection event to see variables.",
    ],
  ])("announces %j as %s", (props, message) => {
    const wrapper = mountBar(props);
    expect(wrapper.find('[role="status"]').text()).toBe(message);
  });
});
