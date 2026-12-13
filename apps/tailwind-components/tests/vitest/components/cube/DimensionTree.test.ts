import { mount } from "@vue/test-utils";
import { describe, it, expect } from "vitest";
import DimensionTree from "../../../../app/components/cube/DimensionTree.vue";
import type { IDimensionNode } from "../../../../app/utils/cube/dimensionNodes";

const countries: IDimensionNode = {
  id: "countries",
  label: "Countries",
  columnType: "ONTOLOGY_ARRAY",
  kind: "dimension",
};

const subpopulations = (children: IDimensionNode[] | null): IDimensionNode => ({
  id: "subpopulations",
  label: "Subpopulations",
  columnType: "REFBACK",
  kind: "navigation",
  refSchemaId: "catalogue-demo",
  refTableId: "Subpopulations",
  cubeTypeName: "Subpopulations_cube",
  children,
});

const status: IDimensionNode = {
  id: "status",
  label: "Status",
  columnType: "ONTOLOGY",
  kind: "dimension",
};

const mountTree = (nodes: IDimensionNode[]) =>
  mount(DimensionTree, { props: { nodes } });

const button = (wrapper: ReturnType<typeof mountTree>, label: string) =>
  wrapper.findAll("button").find((b) => b.text() === label)!;

describe("DimensionTree", () => {
  it("emits the path of a picked dimension", async () => {
    const wrapper = mountTree([status, subpopulations([countries])]);
    await button(wrapper, "Status").trigger("click");
    expect(wrapper.emitted("select")).toEqual([[["status"]]]);
  });

  it("expands a ref without selecting it, and shows its children", async () => {
    const wrapper = mountTree([subpopulations([countries])]);
    const ref = button(wrapper, "Subpopulations");
    expect(ref.attributes("aria-expanded")).toBe("false");
    expect(wrapper.text()).not.toContain("Countries");

    await ref.trigger("click");

    expect(ref.attributes("aria-expanded")).toBe("true");
    expect(wrapper.text()).toContain("Countries");
    expect(wrapper.emitted("select")).toBeUndefined();
  });

  it("emits the full path of a dimension below a ref", async () => {
    const wrapper = mountTree([subpopulations([countries])]);
    await button(wrapper, "Subpopulations").trigger("click");
    await button(wrapper, "Countries").trigger("click");
    expect(wrapper.emitted("select")).toEqual([
      [["subpopulations", "countries"]],
    ]);
  });

  it("asks for the children of a ref that is not loaded yet", async () => {
    const wrapper = mountTree([subpopulations(null)]);
    await button(wrapper, "Subpopulations").trigger("click");
    expect(wrapper.emitted("expand")).toEqual([[["subpopulations"]]]);
    expect(wrapper.text()).toContain("Loading");
    expect(wrapper.emitted("select")).toBeUndefined();
  });

  it("does not ask again after the children arrive", async () => {
    const wrapper = mountTree([subpopulations(null)]);
    await button(wrapper, "Subpopulations").trigger("click");
    await wrapper.setProps({ nodes: [subpopulations([countries])] });
    expect(wrapper.text()).toContain("Countries");
    expect(wrapper.emitted("expand")).toHaveLength(1);
  });

  it("collapses an open ref", async () => {
    const wrapper = mountTree([subpopulations([countries])]);
    const ref = button(wrapper, "Subpopulations");
    await ref.trigger("click");
    await ref.trigger("click");
    expect(ref.attributes("aria-expanded")).toBe("false");
    expect(wrapper.text()).not.toContain("Countries");
  });
});
