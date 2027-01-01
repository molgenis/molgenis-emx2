import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import FieldsOpenButton from "../../../../app/components/fields/FieldsOpenButton.vue";

describe("FieldsOpenButton", () => {
  it("is a small outline button with its label and icon", () => {
    const wrapper = mount(FieldsOpenButton, {
      props: { label: "Customize", icon: "filter" },
    });
    const classes = wrapper.get("button").classes();
    expect(classes).toContain("bg-button-outline");
    expect(classes).toContain("h-button-small");
    expect(wrapper.text()).toContain("Customize");
  });

  it("passes attributes and clicks through to the button", async () => {
    const wrapper = mount(FieldsOpenButton, {
      props: { label: "Customize", icon: "filter" },
      attrs: { "aria-label": "Customize filters", "data-x": "1" },
    });
    await wrapper.get("button").trigger("click");
    expect(wrapper.get("button").attributes("aria-label")).toBe(
      "Customize filters"
    );
    expect(wrapper.get("button").attributes("data-x")).toBe("1");
    expect(wrapper.emitted("click")).toHaveLength(1);
  });
});
