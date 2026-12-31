import { mountSuspended } from "@nuxt/test-utils/runtime";
import { describe, expect, it } from "vitest";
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
      { label: "Catalogue", href: "/shop/catalogue", current: undefined },
      { label: "Selection", href: "/shop/selection", current: "page" },
    ]);
  });
});
