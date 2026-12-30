import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import RangeSlider from "../../../app/components/RangeSlider.vue";

function mountSlider() {
  const wrapper = mount(RangeSlider, {
    props: {
      id: "year",
      min: 1900,
      max: 2050,
      minLabel: "From",
      maxLabel: "To",
      modelValue: [1950, 1980],
    },
  });
  return {
    wrapper,
    from: wrapper.get("#year-from"),
    to: wrapper.get("#year-to"),
  };
}

describe("RangeSlider", () => {
  it("shows the new range while moving, and updates the value on release", async () => {
    const { wrapper, from } = mountSlider();

    (from.element as HTMLInputElement).value = "1960";
    await from.trigger("input");
    expect(wrapper.get("output").text()).toBe("1960 – 1980");
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();

    await from.trigger("change");
    expect(wrapper.emitted("update:modelValue")).toEqual([[[1960, 1980]]]);
  });

  it("does not let the handles pass each other", async () => {
    const { wrapper, from, to } = mountSlider();

    await from.setValue("2000");
    expect(wrapper.get("output").text()).toBe("1980 – 1980");

    await to.setValue("1910");
    expect(wrapper.get("output").text()).toBe("1980 – 1980");
  });
});
