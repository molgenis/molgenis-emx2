import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import DashboardPanelFrame from "../../../../app/components/dashboard/DashboardPanelFrame.vue";

const frame = (props = {}, slots = {}) =>
  mount(DashboardPanelFrame, {
    props: { title: "Count of things", ...props },
    slots: { default: "<p>body</p>", ...slots },
  });

describe("DashboardPanelFrame", () => {
  it("labels its region by the title heading", () => {
    const wrapper = frame({ level: 4 });
    const heading = wrapper.get("h4");
    expect(heading.text()).toBe("Count of things");
    const section = wrapper.get("section");
    expect(section.attributes("aria-labelledby")).toBe(
      heading.attributes("id")
    );
    expect(wrapper.get("[role=region]").attributes("aria-label")).toBe(
      "Count of things, content"
    );
  });

  it("puts actions in the header, the body in the region and the footer last in one order", () => {
    const wrapper = frame(
      { footer: true },
      {
        actions: "<button>menu</button>",
        footer: "<p>total</p>",
        note: "<p>note</p>",
      }
    );
    expect(wrapper.get("header").text()).toContain("menu");
    expect(wrapper.get("[role=region]").text()).toBe("body");
    const footer = wrapper.get("footer");
    expect(footer.text()).toBe("totalnote");
    expect(footer.find("[data-watermark]").exists()).toBe(true);
    expect(
      wrapper.get("section").element.lastElementChild === footer.element
    ).toBe(true);
  });

  it("has no footer unless asked", () => {
    expect(frame({}, { footer: "<p>total</p>" }).find("footer").exists()).toBe(
      false
    );
  });

  it("shows the error in place of the body and asks to retry", async () => {
    const wrapper = frame({ error: "It broke" });
    expect(wrapper.get("[role=alert]").text()).toContain("It broke");
    expect(wrapper.text()).not.toContain("body");
    await wrapper.get("[role=alert] button").trigger("click");
    expect(wrapper.emitted("retry")).toHaveLength(1);
    expect(
      frame({ error: "It broke", retryable: false })
        .find("[role=alert] button")
        .exists()
    ).toBe(false);
  });

  it("says Loading and marks itself busy while it waits", () => {
    const wrapper = frame({ waiting: true });
    expect(wrapper.get("[role=status]").text()).toBe("Loading");
    expect(wrapper.text()).not.toContain("body");
    expect(wrapper.get("section").attributes("aria-busy")).toBe("true");
  });
});
