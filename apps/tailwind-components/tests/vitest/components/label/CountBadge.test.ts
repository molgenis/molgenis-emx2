import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import CountBadge from "../../../../app/components/label/CountBadge.vue";

describe("CountBadge", () => {
  it("shows the count and names it for screen readers", () => {
    const badge = mount(CountBadge, {
      props: { count: 7, label: "variables in the cart" },
    });
    expect(badge.find("[aria-hidden=true]").text()).toBe("7");
    expect(badge.find(".sr-only").text()).toBe("7 variables in the cart");
  });

  it("caps a large count visually but not for screen readers", () => {
    const badge = mount(CountBadge, { props: { count: 250 } });
    expect(badge.find("[aria-hidden=true]").text()).toBe("99+");
    expect(badge.find(".sr-only").text()).toBe("250");
  });

  it("shortens a count from 1,000 below the cap, exact for screen readers", () => {
    const badge = mount(CountBadge, {
      props: { count: 12345, max: Infinity, label: "selections" },
    });
    expect(badge.find("[aria-hidden=true]").text()).toBe("12.3k");
    expect(badge.find(".sr-only").text()).toBe("12,345 selections");
  });
});
