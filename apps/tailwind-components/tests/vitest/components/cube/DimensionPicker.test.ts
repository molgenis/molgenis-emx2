import { mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import { nextTick } from "vue";
import DimensionPicker from "../../../../app/components/cube/DimensionPicker.vue";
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

const mounted: VueWrapper[] = [];

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const mountPicker = (
  nodes: IDimensionNode[],
  props: { alwaysOpen?: boolean } = {}
) => {
  const wrapper = mount(DimensionPicker, {
    props: { nodes, rootLabel: "Collections", ...props },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  return wrapper;
};

type Picker = ReturnType<typeof mountPicker>;

const button = (wrapper: Picker, label: string) =>
  wrapper.findAll("button").find((b) => b.text() === label)!;

const open = async (wrapper: Picker) => {
  await button(wrapper, "Pick a dimension").trigger("click");
  return wrapper;
};

const items = (wrapper: Picker) =>
  wrapper.findAll("[role=group] li button").map((b) => b.text());

describe("DimensionPicker", () => {
  it("is a closed dropdown that lists the root columns when it opens", async () => {
    const wrapper = mountPicker([status, ref("subpopulations", [countries])]);
    const trigger = button(wrapper, "Pick a dimension");
    expect(trigger.attributes("aria-expanded")).toBe("false");
    expect(items(wrapper)).toEqual([]);

    await trigger.trigger("click");

    expect(trigger.attributes("aria-expanded")).toBe("true");
    expect(trigger.attributes("aria-controls")).toBe(
      wrapper.find("[role=group]").attributes("id")
    );
    expect(items(wrapper)).toEqual(["Status", "Subpopulations"]);
  });

  it("emits the path of a picked dimension and closes", async () => {
    const wrapper = await open(mountPicker([status]));
    await button(wrapper, "Status").trigger("click");
    expect(wrapper.emitted("select")).toEqual([[["status"]]]);
    expect(items(wrapper)).toEqual([]);
  });

  it("replaces the list with the columns of a ref, and does not pick it", async () => {
    const wrapper = await open(
      mountPicker([status, ref("subpopulations", [countries])])
    );
    await button(wrapper, "Subpopulations").trigger("click");
    expect(items(wrapper)).toContain("Countries");
    expect(items(wrapper)).not.toContain("Status");
    expect(wrapper.emitted("select")).toBeUndefined();
    expect(wrapper.emitted("expand")).toBeUndefined();
  });

  it("emits the full path of a dimension below refs", async () => {
    const wrapper = await open(
      mountPicker([ref("subpopulations", [ref("contacts", [status])])])
    );
    await button(wrapper, "Subpopulations").trigger("click");
    await button(wrapper, "Contacts").trigger("click");
    await button(wrapper, "Status").trigger("click");
    expect(wrapper.emitted("select")).toEqual([
      [["subpopulations", "contacts", "status"]],
    ]);
  });

  it("leads back with a breadcrumb to each earlier table", async () => {
    const wrapper = await open(
      mountPicker([status, ref("subpopulations", [ref("contacts", [status])])])
    );
    await button(wrapper, "Subpopulations").trigger("click");
    await button(wrapper, "Contacts").trigger("click");
    const crumbs = () =>
      wrapper.findAll("nav li").map((li) => li.text().replace(/\s+/g, " "));
    expect(crumbs()).toEqual(["Collections", "Subpopulations", "Contacts"]);
    expect(wrapper.find("nav [aria-current=location]").text()).toBe("Contacts");

    await button(wrapper, "Subpopulations").trigger("click");
    expect(wrapper.find("nav [aria-current=location]").text()).toBe(
      "Subpopulations"
    );
    expect(items(wrapper)).toContain("Contacts");

    await button(wrapper, "Collections").trigger("click");
    expect(items(wrapper)).toEqual(["Status", "Subpopulations"]);
    expect(wrapper.find("nav").exists()).toBe(false);
  });

  it("moves focus to the new list after a drill-in and back", async () => {
    const wrapper = await open(
      mountPicker([ref("subpopulations", [countries])])
    );
    await button(wrapper, "Subpopulations").trigger("click");
    await nextTick();
    const group = wrapper.find("[role=group]");
    expect(document.activeElement).toBe(group.element);
    expect(group.attributes("aria-label")).toBe("Subpopulations");
  });

  it("asks for the columns of an unloaded ref once and shows Loading", async () => {
    const wrapper = await open(mountPicker([ref("subpopulations", null)]));
    await button(wrapper, "Subpopulations").trigger("click");
    expect(wrapper.emitted("expand")).toEqual([[["subpopulations"]]]);
    expect(wrapper.text()).toContain("Loading");

    await wrapper.setProps({ nodes: [ref("subpopulations", [countries])] });
    expect(items(wrapper)).toContain("Countries");
    expect(wrapper.emitted("expand")).toHaveLength(1);
  });

  it("shows the error of a failed load and asks again on Try again", async () => {
    const wrapper = await open(
      mountPicker([
        ref("subpopulations", null, "Could not load subpopulations."),
      ])
    );
    await button(wrapper, "Subpopulations").trigger("click");
    expect(wrapper.find("[role=alert]").text()).toBe(
      "Could not load subpopulations."
    );
    await button(wrapper, "Try again").trigger("click");
    expect(wrapper.emitted("expand")).toEqual([
      [["subpopulations"]],
      [["subpopulations"]],
    ]);
  });

  it("says so when a table has no dimensions to pick", async () => {
    const wrapper = await open(mountPicker([]));
    expect(wrapper.text()).toContain("No dimensions to pick here.");
  });

  it("closes on Escape and gives focus back to the trigger", async () => {
    const wrapper = await open(mountPicker([status]));
    await wrapper.find("[role=group]").trigger("keydown", { key: "Escape" });
    expect(items(wrapper)).toEqual([]);
    expect(document.activeElement).toBe(
      button(wrapper, "Pick a dimension").element
    );
  });

  it("closes on a click outside", async () => {
    const wrapper = await open(mountPicker([status]));
    document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
    await nextTick();
    expect(items(wrapper)).toEqual([]);
  });

  it("shows the list with no trigger when always open, as in a menu", () => {
    const wrapper = mountPicker([status], { alwaysOpen: true });
    expect(
      wrapper.findAll("button").some((b) => b.text() === "Pick a dimension")
    ).toBe(false);
    expect(items(wrapper)).toEqual(["Status"]);
  });
});
