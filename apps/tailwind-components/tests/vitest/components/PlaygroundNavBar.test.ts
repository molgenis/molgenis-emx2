import { mountSuspended } from "@nuxt/test-utils/runtime";
import { describe, expect, it } from "vitest";
import { defineComponent, h } from "vue";
import PlaygroundNavBar from "../../../app/PlaygroundNavBar.vue";
import ThemeSwitch from "../../../app/components/ThemeSwitch.vue";

describe("PlaygroundNavBar", () => {
  it("applies the selected theme when the page also renders a theme switch", async () => {
    const NavBarWithThemeSwitch = defineComponent({
      setup: () => () =>
        h("div", [h(PlaygroundNavBar), h(ThemeSwitch, { compact: true })]),
    });
    const wrapper = await mountSuspended(NavBarWithThemeSwitch);

    for (const theme of ["dark", "molgenis", "light"]) {
      await wrapper.get(`input[value="${theme}"]`).setValue();

      await expect
        .poll(() => document.documentElement.getAttribute("data-theme"))
        .toBe(theme);
    }
  });
});
