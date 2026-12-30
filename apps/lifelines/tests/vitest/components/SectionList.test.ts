import { mount, type VueWrapper } from "@vue/test-utils";
import { beforeEach, describe, expect, it } from "vitest";
import SectionList from "../../../app/components/SectionList.vue";
import type { SectionSelection } from "../../../app/utils/variableFilter";

const sections = [
  { name: "Lifestyle", subsections: ["Smoking", "Stress"] },
  { name: "Mental health", subsections: ["Anxiety", "Stress"] },
];

describe("SectionList", () => {
  let wrapper: VueWrapper;

  beforeEach(() => {
    wrapper = mount(SectionList, {
      props: {
        sections,
        modelValue: null,
        "onUpdate:modelValue": (value: SectionSelection | null) =>
          wrapper.setProps({ modelValue: value }),
      },
    });
  });

  async function click(label: string) {
    const button = wrapper
      .findAll("button")
      .find((candidate) => candidate.text() === label);
    await button!.trigger("click");
  }

  function labelsWith(attribute: "aria-expanded" | "aria-pressed") {
    return wrapper
      .findAll(`button[${attribute}="true"]`)
      .map((button) => button.text());
  }

  it("starts with all sections closed and nothing selected", () => {
    expect(labelsWith("aria-expanded")).toEqual([]);
    expect(labelsWith("aria-pressed")).toEqual([]);
  });

  it("opens one section at a time", async () => {
    await click("Lifestyle");
    expect(labelsWith("aria-expanded")).toEqual(["Lifestyle"]);

    await click("Mental health");
    expect(labelsWith("aria-expanded")).toEqual(["Mental health"]);
  });

  it("closes an open section when it is clicked", async () => {
    await click("Lifestyle");
    await click("Lifestyle");
    expect(labelsWith("aria-expanded")).toEqual([]);
  });

  it("selects one subsection at a time", async () => {
    await click("Smoking");
    expect(labelsWith("aria-pressed")).toEqual(["Smoking"]);

    await click("Anxiety");
    expect(labelsWith("aria-pressed")).toEqual(["Anxiety"]);
  });

  it("selects a whole section instead of a subsection", async () => {
    await click("Smoking");
    await click("All of Lifestyle");
    expect(labelsWith("aria-pressed")).toEqual(["All of Lifestyle"]);
    expect(wrapper.emitted("update:modelValue")).toEqual([
      [{ type: "subsection", name: "Smoking" }],
      [{ type: "section", name: "Lifestyle" }],
    ]);
  });

  it("deselects a selected subsection when it is clicked", async () => {
    await click("Smoking");
    await click("Smoking");
    expect(labelsWith("aria-pressed")).toEqual([]);
  });

  it("keeps the selection when a section is opened or closed", async () => {
    await click("Lifestyle");
    await click("Smoking");
    await click("Mental health");
    expect(labelsWith("aria-pressed")).toEqual(["Smoking"]);
  });
});
