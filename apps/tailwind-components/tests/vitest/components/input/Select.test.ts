import { enableAutoUnmount, mount } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import Select from "../../../../app/components/input/Select.vue";

enableAutoUnmount(afterEach);

describe("input/Select", () => {
  it("shows the option that the model value names", () => {
    const wrapper = mount(Select, {
      props: { id: "s", options: ["a", "b", "c"], modelValue: "c" },
      attachTo: document.body,
    });
    expect((wrapper.element as HTMLSelectElement).value).toBe("c");
  });

  it("emits the chosen option", async () => {
    const wrapper = mount(Select, {
      props: { id: "s", options: ["a", "b"], modelValue: "a" },
      attachTo: document.body,
    });
    await wrapper.setValue("b");
    expect(wrapper.emitted("update:modelValue")).toEqual([["b"]]);
  });
});
