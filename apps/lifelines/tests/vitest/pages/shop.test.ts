import { mountSuspended } from "@nuxt/test-utils/runtime";
import { describe, expect, it } from "vitest";
import { nextTick } from "vue";
import { useSelection } from "../../../app/composables/useSelection";
import Shop from "../../../app/pages/shop.vue";

describe("Shop", () => {
  it("links each tab to its own page and marks the current one", async () => {
    const wrapper = await mountSuspended(Shop, {
      route: "/shop/selection",
      global: { stubs: { NuxtPage: true } },
    });

    const tabs = wrapper.findAll("nav a").map((tab) => ({
      label: tab.text(),
      href: tab.attributes("href"),
      current: tab.attributes("aria-current"),
    }));

    expect(tabs).toEqual([
      { label: "Catalogue", href: "#/shop/catalogue", current: undefined },
      { label: "Selection (0)", href: "#/shop/selection", current: "page" },
    ]);
  });

  it("shows the number of selected variables, not of selected cells", async () => {
    const wrapper = await mountSuspended(Shop, {
      route: "/shop/catalogue",
      global: { stubs: { NuxtPage: true } },
    });

    useSelection().value = { 7: [1, 2], 8: [1] };
    await nextTick();

    expect(wrapper.findAll("nav a")[1]?.text()).toBe("Selection (2)");
  });
});
