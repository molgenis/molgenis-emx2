import { mount } from "@vue/test-utils";
import { afterEach, describe, expect, test } from "vitest";
import ColumnBadges from "../../../app/components/schema/ColumnBadges.vue";

function cutOff(yes: boolean) {
  Object.defineProperty(HTMLElement.prototype, "scrollWidth", {
    configurable: true,
    get: () => (yes ? 300 : 100),
  });
  Object.defineProperty(HTMLElement.prototype, "clientWidth", {
    configurable: true,
    get: () => 100,
  });
}

function mountWard() {
  return mount(ColumnBadges, {
    props: {
      column: {
        name: "ward",
        table: "Patient",
        columnType: "STRING",
        required: "if(age > 18) 'A ward is required for adult patients'",
      },
    },
  });
}

afterEach(() => {
  delete (HTMLElement.prototype as any).scrollWidth;
  delete (HTMLElement.prototype as any).clientWidth;
});

describe("the badges of a column", () => {
  test("show a cut off expression in full on click, on top of the row", async () => {
    cutOff(true);
    const wrapper = mountWard();
    const badge = wrapper.get("button");

    await badge.trigger("pointerenter");
    await badge.trigger("click");
    expect(badge.attributes("aria-expanded")).toBe("true");
    const panel = wrapper.get(`#${badge.attributes("aria-controls")}`);
    expect(panel.classes()).toContain("absolute");
    expect(panel.text()).toContain("A ward is required for adult patients");

    await panel.trigger("click");
    expect(badge.attributes("aria-expanded")).toBe("false");
    expect(wrapper.find(".absolute").exists()).toBe(false);
  });

  test("do not offer to open an expression that fits", async () => {
    cutOff(false);
    const badge = mountWard().get("button");

    await badge.trigger("pointerenter");
    await badge.trigger("click");
    expect(badge.attributes("aria-expanded")).toBeUndefined();
  });
});
