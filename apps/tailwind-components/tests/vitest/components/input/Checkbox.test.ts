import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import Checkbox from "../../../../app/components/input/Checkbox.vue";

describe("Checkbox size", () => {
  it("is 20px by default and 16px when small", () => {
    expect(mount(Checkbox).classes()).toEqual(
      expect.arrayContaining(["w-5", "h-5"])
    );
    const small = mount(Checkbox, { props: { size: "small" } });
    expect(small.classes()).toEqual(expect.arrayContaining(["w-4", "h-4"]));
    expect(small.classes()).not.toContain("w-5");
  });
});
