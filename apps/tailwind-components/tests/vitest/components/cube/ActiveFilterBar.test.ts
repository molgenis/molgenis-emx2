import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import ActiveFilterBar from "../../../../app/components/cube/ActiveFilterBar.vue";

const groups = [
  {
    id: "Collections",
    label: "Collections",
    filters: [
      { key: "a", label: "Status: Active" },
      { key: "b", label: "Countries: none" },
    ],
  },
  {
    id: "Subpopulations",
    label: "Subpopulations",
    filters: [{ key: "c", label: "Status: Open" }],
  },
];

const mountBar = () => mount(ActiveFilterBar, { props: { groups } });

describe("ActiveFilterBar", () => {
  it("shows one chip per selection, in the groups it is given", () => {
    const wrapper = mountBar();
    expect(wrapper.findAll("h3").map((h) => h.text())).toEqual([
      "Collections",
      "Subpopulations",
    ]);
    expect(wrapper.findAll("ul").map((ul) => ul.findAll("li").length)).toEqual([
      2, 1,
    ]);
  });

  it("emits the key of the chip that was clicked, and no other", async () => {
    const wrapper = mountBar();
    await wrapper.findAll("button")[1]!.trigger("click");
    expect(wrapper.emitted("remove")).toEqual([["b"]]);
  });

  it("names each chip with its visible text first, and says it removes", () => {
    const names = mountBar()
      .findAll("button")
      .map((button) => button.text());
    expect(names).toEqual([
      "Status: Active , remove filter",
      "Countries: none , remove filter",
      "Status: Open , remove filter",
      "Clear all",
    ]);
  });

  it("ends with Clear all, which emits clearAll and no remove", async () => {
    const wrapper = mountBar();
    const buttons = wrapper.findAll("button");
    const last = buttons[buttons.length - 1]!;
    expect(last.text()).toBe("Clear all");
    await last.trigger("click");
    expect(wrapper.emitted("clearAll")).toEqual([[]]);
    expect(wrapper.emitted("remove")).toBeUndefined();
  });

  it("renders nothing when no filter is active", () => {
    const wrapper = mount(ActiveFilterBar, { props: { groups: [] } });
    expect(wrapper.html()).toBe("<!--v-if-->");
  });
});
