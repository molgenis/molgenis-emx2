import { flushPromises, mount } from "@vue/test-utils";
import { describe, expect, it, vi } from "vitest";
import FilterFacet from "./Facet.vue";

const request = {
  schemaId: "demo",
  tableId: "Resources",
  paths: ["countries"],
  filter: {},
};
const finland = { name: "Finland", count: 9, children: [] };
const sweden = { name: "Sweden", count: 4, children: [] };

function mountFacet(props: Record<string, any> = {}) {
  return mount(FilterFacet, {
    props: {
      label: "Countries",
      modelValue: [],
      request,
      loadFacet: vi.fn().mockResolvedValue([finland]),
      loadTerms: vi.fn().mockResolvedValue([]),
      ...props,
    },
    global: { stubs: { VDropdown: true } },
  });
}

describe("FilterFacet", () => {
  it("shows the count at the end of the label and emits the selection as conditions", async () => {
    const wrapper = mountFacet();
    await flushPromises();
    expect(wrapper.text()).toContain("Finland (9)");

    await wrapper.find('input[name="Finland"]').trigger("click");

    expect(wrapper.emitted("update:modelValue")).toEqual([
      [[{ name: "Finland" }]],
    ]);
  });

  it("loads again when the request changes, not when an equal request is passed", async () => {
    const loadFacet = vi.fn().mockResolvedValue([finland]);
    const wrapper = mountFacet({ loadFacet });
    await flushPromises();

    await wrapper.setProps({ request: { ...request } });
    expect(loadFacet).toHaveBeenCalledTimes(1);

    await wrapper.setProps({
      request: { ...request, filter: { _search: "life" } },
    });
    expect(loadFacet).toHaveBeenCalledTimes(2);
  });

  it("ignores a response that arrives after a newer request", async () => {
    let answerFirst: (options: any[]) => void = () => {};
    const loadFacet = vi
      .fn()
      .mockReturnValueOnce(new Promise((resolve) => (answerFirst = resolve)))
      .mockResolvedValueOnce([sweden]);
    const wrapper = mountFacet({ loadFacet });

    await wrapper.setProps({
      request: { ...request, filter: { _search: "life" } },
    });
    await flushPromises();
    answerFirst([finland]);
    await flushPromises();

    expect(loadFacet.mock.calls[0]![0].signal.aborted).toBe(true);
    expect(wrapper.text()).toContain("Sweden (4)");
    expect(wrapper.text()).not.toContain("Finland");
  });

  it("keeps a selected option without results, so it can be deselected", async () => {
    const loadTerms = vi.fn().mockResolvedValue([{ name: "Spain" }]);
    const wrapper = mountFacet({ modelValue: [{ name: "Spain" }], loadTerms });
    await flushPromises();

    expect(loadTerms).toHaveBeenCalledWith(["Spain"]);
    expect(wrapper.text()).toContain("Spain (0)");
    await wrapper.find('input[name="Spain"]').trigger("click");
    expect(wrapper.emitted("update:modelValue")).toEqual([[[]]]);
  });

  it("shows a message when the options cannot be loaded", async () => {
    const wrapper = mountFacet({
      loadFacet: vi.fn().mockRejectedValue(new Error("down")),
    });
    await flushPromises();

    expect(wrapper.text()).toContain("Couldn't load options for this filter.");
  });
});
