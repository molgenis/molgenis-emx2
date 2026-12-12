import { describe, it, expect } from "vitest";
import { mount } from "@vue/test-utils";
import TopicTree from "../../../../app/components/variableGrid/TopicTree.vue";
import type { ITopic } from "../../../../types/variableGrid";

const topics: ITopic[] = [
  { name: "Lifestyle", ontologyTermURI: "https://x/lifestyle" },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Anthropometry" },
];

function mountTree(modelValue: string[] = []) {
  return mount(TopicTree, { props: { id: "tree", topics, modelValue } });
}

describe("TopicTree", () => {
  it("shows the root topics and hides subtopics until expanded", async () => {
    const wrapper = mountTree();
    expect(wrapper.text()).toContain("Lifestyle");
    expect(wrapper.text()).not.toContain("Diet");
    const expander = wrapper.find("button");
    expect(expander.attributes("aria-expanded")).toBe("false");
    await expander.trigger("click");
    expect(expander.attributes("aria-expanded")).toBe("true");
    expect(wrapper.text()).toContain("Diet");
  });

  it("emits the ticked topic", async () => {
    const wrapper = mountTree();
    await wrapper.findAll('input[type="checkbox"]')[1]!.setValue(true);
    expect(wrapper.emitted("update:modelValue")).toEqual([[["Anthropometry"]]]);
  });

  it("shows a partly selected parent as indeterminate", async () => {
    const wrapper = mountTree(["Diet"]);
    const parent = wrapper.find('input[type="checkbox"]');
    expect((parent.element as HTMLInputElement).indeterminate).toBe(true);
  });

  it("covers the subtopics of a selected topic and disables them", async () => {
    const wrapper = mountTree(["Lifestyle"]);
    await wrapper.find("button").trigger("click");
    const child = wrapper.findAll('input[type="checkbox"]')[1]!;
    expect((child.element as HTMLInputElement).checked).toBe(true);
    expect(child.attributes("disabled")).toBeDefined();
  });

  it("links a topic to its ontology term", () => {
    expect(mountTree().find('a[href="https://x/lifestyle"]').text()).toContain(
      "More about Lifestyle"
    );
  });
});
