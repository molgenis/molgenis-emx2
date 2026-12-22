import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import InputFile from "./InputFile.vue";

describe("InputFile", () => {
  it("empties the native input when the value becomes empty, so the same file can be chosen again", async () => {
    const writes: string[] = [];
    const wrapper = mount(InputFile, {
      props: { id: "file", modelValue: new File(["a"], "a.vcf") },
    });
    const input = wrapper.get('input[type="file"]').element;
    Object.defineProperty(input, "value", {
      get: () => "C:\\fakepath\\a.vcf",
      set: (value: string) => writes.push(value),
      configurable: true,
    });

    await wrapper.setProps({ modelValue: null });

    expect(writes).toEqual([""]);
    expect(wrapper.get("input[placeholder]").attributes("placeholder")).toBe(
      ""
    );
  });
});
