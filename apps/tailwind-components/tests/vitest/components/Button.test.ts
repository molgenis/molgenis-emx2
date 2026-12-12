import { mount } from "@vue/test-utils";
import { expect, it } from "vitest";
import Button from "../../../app/components/Button.vue";
import FloatingVue from "floating-vue";
import "floating-vue/dist/style.css"; // Ensure styles are loaded

const wrapper = mount(Button, {
  global: {
    plugins: [FloatingVue], // Register the plugin
  },
});

it("should use the primary text class by default", async () => {
  expect(wrapper.html()).toContain("text-button-primary");
  expect(wrapper.html()).toContain("bg-button-primary");
});

it("link type uses the link colours, which read on a table background", () => {
  const link = mount(Button, {
    props: { type: "link", label: "Topic" },
    global: { plugins: [FloatingVue] },
  });
  expect(link.classes()).toEqual(
    expect.arrayContaining([
      "text-link",
      "hover:text-link-hover",
      "hover:bg-hover",
    ])
  );
  expect(link.classes()).not.toContain("text-button-text");
});
