import { mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import VariableSearch from "../../../app/components/VariableSearch.vue";

describe("VariableSearch", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("searches once, after typing has stopped", async () => {
    const wrapper = mount(VariableSearch, { props: { modelValue: "" } });
    const input = wrapper.get("input");

    await input.setValue("smo");
    vi.advanceTimersByTime(100);
    await input.setValue("smoking ");
    expect(wrapper.emitted("update:modelValue")).toBeUndefined();

    vi.advanceTimersByTime(1000);
    expect(wrapper.emitted("update:modelValue")).toEqual([["smoking"]]);
  });
});
