import { mount } from "@vue/test-utils";
import { describe, it, expect } from "vitest";
import DimensionTree from "../../../../app/components/cube/DimensionTree.vue";
import type {
  IDimensionNode,
  INavigationNode,
} from "../../../../app/utils/cube/dimensionNodes";

const countries: IDimensionNode = {
  id: "countries",
  label: "Countries",
  columnType: "ONTOLOGY_ARRAY",
  kind: "dimension",
};

const status: IDimensionNode = {
  id: "status",
  label: "Status",
  columnType: "ONTOLOGY",
  kind: "dimension",
};

const ref = (
  id: string,
  children: IDimensionNode[] | null,
  error?: string
): INavigationNode => ({
  id,
  label: id[0]!.toUpperCase() + id.slice(1),
  columnType: "REFBACK",
  kind: "navigation",
  refSchemaId: "catalogue-demo",
  refTableId: id,
  cubeTypeName: `${id}_cube`,
  children,
  error,
});

const subpopulations = (children: IDimensionNode[] | null, error?: string) =>
  ref("subpopulations", children, error);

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
    const toggle = button(wrapper, "Subpopulations");
    expect(toggle.attributes("aria-expanded")).toBe("false");
    expect(wrapper.text()).not.toContain("Countries");

    await toggle.trigger("click");

    expect(toggle.attributes("aria-expanded")).toBe("true");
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

  it("asks for the children of a ref that is not loaded, once, however often it opens", async () => {
    const wrapper = mountTree([subpopulations(null)]);
    const toggle = button(wrapper, "Subpopulations");
    await toggle.trigger("click");
    expect(wrapper.emitted("expand")).toEqual([[["subpopulations"]]]);
    expect(wrapper.text()).toContain("Loading");
    expect(wrapper.emitted("select")).toBeUndefined();

    await wrapper.setProps({ nodes: [subpopulations([countries])] });
    expect(wrapper.text()).toContain("Countries");
    await toggle.trigger("click");
    await toggle.trigger("click");
    expect(wrapper.emitted("expand")).toHaveLength(1);
  });

  it("asks for the children of an unloaded ref inside a ref, with the full path", async () => {
    const wrapper = mountTree([subpopulations([ref("contacts", null)])]);
    await button(wrapper, "Subpopulations").trigger("click");
    await button(wrapper, "Contacts").trigger("click");
    expect(wrapper.emitted("expand")).toEqual([
      [["subpopulations", "contacts"]],
    ]);
  });

  it("collapses an open ref", async () => {
    const wrapper = mountTree([subpopulations([countries])]);
    const toggle = button(wrapper, "Subpopulations");
    await toggle.trigger("click");
    await toggle.trigger("click");
    expect(toggle.attributes("aria-expanded")).toBe("false");
    expect(wrapper.text()).not.toContain("Countries");
  });

  it("shows a caret on a ref that turns with its open state, and none on a dimension", async () => {
    const wrapper = mountTree([status, subpopulations([countries])]);
    const toggle = button(wrapper, "Subpopulations");
    const caret = () => toggle.find("[data-caret]");
    expect(button(wrapper, "Status").find("[data-caret]").exists()).toBe(false);
    expect(caret().classes()).not.toContain("rotate-90");
    await toggle.trigger("click");
    expect(caret().classes()).toContain("rotate-90");
    expect(caret().attributes("aria-hidden")).toBe("true");
  });

  it("shows the error of a failed load and asks again on retry", async () => {
    const wrapper = mountTree([
      subpopulations(null, "Could not load subpopulations."),
    ]);
    await button(wrapper, "Subpopulations").trigger("click");
    expect(wrapper.text()).toContain("Could not load subpopulations.");
    expect(wrapper.text()).not.toContain("Loading");

    await button(wrapper, "Try again").trigger("click");
    expect(wrapper.emitted("expand")).toEqual([
      [["subpopulations"]],
      [["subpopulations"]],
    ]);
  });

  it("says so when a table has no dimensions to pick", async () => {
    const empty = mountTree([]);
    expect(empty.text()).toBe(
      "No dimensions to pick here. You may not be allowed to see counts for this table."
    );

    const wrapper = mountTree([subpopulations([])]);
    await button(wrapper, "Subpopulations").trigger("click");
    expect(wrapper.text()).toContain("No dimensions to pick here.");
  });
});
