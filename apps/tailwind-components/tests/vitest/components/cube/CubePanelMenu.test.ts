import { enableAutoUnmount, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import { defineComponent } from "vue";
import CubePanelMenu from "../../../../app/components/cube/CubePanelMenu.vue";
import type { CubeOrder, ICubeLayout } from "../../../../types/cube";

enableAutoUnmount(afterEach);

const VDropdownStub = defineComponent({
  emits: ["update:shown", "apply-hide", "apply-show"],
  setup: () => ({ hide: () => {} }),
  template: `<div><slot /><div class="popper"><slot name="popper" :hide="hide" /></div></div>`,
});

function mountMenu(
  over: {
    layout?: ICubeLayout;
    first?: boolean;
    last?: boolean;
    view?: "chart" | "table";
    order?: CubeOrder;
    orders?: CubeOrder[];
    canChangeDimension?: boolean;
  } = {}
) {
  return mount(CubePanelMenu, {
    attachTo: document.body,
    props: {
      layout: { height: "full", width: 1 },
      first: false,
      last: false,
      ...over,
    },
    global: { stubs: { VDropdown: VDropdownStub, BaseIcon: true } },
  });
}

const item = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((button) => button.text() === label)!;

const trigger = (wrapper: VueWrapper) => item(wrapper, "Panel options");

describe("the panel options menu", () => {
  it("is one icon button named Panel options, and lists the options in order", () => {
    const wrapper = mountMenu();
    expect(trigger(wrapper).attributes("aria-haspopup")).toBe("menu");
    expect(wrapper.findAll("button").map((button) => button.text())).toEqual([
      "Panel options",
      "Move earlier",
      "Move later",
      "Full",
      "Half",
      "1 column",
      "2 columns",
      "3 columns",
      "Remove panel",
    ]);
    expect(wrapper.find('[role="menu"]').exists()).toBe(true);
  });

  it.each([
    [{ first: true, last: false }, ["Move earlier"]],
    [{ first: false, last: true }, ["Move later"]],
    [{ first: false, last: false }, []],
    [{ first: true, last: true }, ["Move earlier", "Move later"]],
  ])("disables the moves that %j cannot make", (position, disabled) => {
    const wrapper = mountMenu(position);
    expect(
      ["Move earlier", "Move later"].filter(
        (label) => item(wrapper, label).attributes("disabled") !== undefined
      )
    ).toEqual(disabled);
  });

  it("marks the current height and width for a screen reader", () => {
    const wrapper = mountMenu({ layout: { height: "half", width: 3 } });
    const checked = wrapper
      .findAll('[role="menuitemradio"]')
      .filter((button) => button.attributes("aria-checked") === "true")
      .map((button) => button.text());
    expect(checked).toEqual(["Half", "3 columns"]);
  });

  it("emits the new layout, the move and the removal", async () => {
    const wrapper = mountMenu({ layout: { height: "full", width: 1 } });
    await item(wrapper, "Half").trigger("click");
    await item(wrapper, "2 columns").trigger("click");
    await item(wrapper, "Move later").trigger("click");
    await item(wrapper, "Move earlier").trigger("click");
    await item(wrapper, "Remove panel").trigger("click");
    expect(wrapper.emitted("update:layout")).toEqual([
      [{ height: "half", width: 1 }],
      [{ height: "full", width: 2 }],
    ]);
    expect(wrapper.emitted("move")).toEqual([[1], [-1]]);
    expect(wrapper.emitted("remove")).toHaveLength(1);
  });

  it("returns focus to the button after a choice", async () => {
    const wrapper = mountMenu();
    item(wrapper, "Half").element.focus();
    await item(wrapper, "Half").trigger("click");
    expect(document.activeElement).toBe(trigger(wrapper).element);
  });

  it("closes on Escape and returns focus to the button", async () => {
    const wrapper = mountMenu();
    item(wrapper, "Half").element.focus();
    await item(wrapper, "Half").trigger("keydown", { key: "Escape" });
    expect(document.activeElement).toBe(trigger(wrapper).element);
  });

  it("moves focus with the arrow keys, skips a disabled item and wraps", async () => {
    const wrapper = mountMenu({ first: true });
    const menu = wrapper.find('[role="menu"]');
    item(wrapper, "Move later").element.focus();
    await menu.trigger("keydown", { key: "ArrowDown" });
    expect(document.activeElement).toBe(item(wrapper, "Full").element);
    await menu.trigger("keydown", { key: "ArrowUp" });
    expect(document.activeElement).toBe(item(wrapper, "Move later").element);
    await menu.trigger("keydown", { key: "ArrowUp" });
    expect(document.activeElement).toBe(item(wrapper, "Remove panel").element);
    await menu.trigger("keydown", { key: "ArrowDown" });
    expect(document.activeElement).toBe(item(wrapper, "Move later").element);
  });

  it("for a chart lists Show table, Change dimension and the order choices before the moves", () => {
    const wrapper = mountMenu({
      view: "chart",
      order: "count",
      orders: ["count", "label"],
      canChangeDimension: true,
    });
    expect(wrapper.findAll("button").map((button) => button.text())).toEqual([
      "Panel options",
      "Show table",
      "Change dimension",
      "Count",
      "Label",
      "Move earlier",
      "Move later",
      "Full",
      "Half",
      "1 column",
      "2 columns",
      "3 columns",
      "Remove panel",
    ]);
  });

  it("offers Show chart while the table shows, and the order only when the panel has one", () => {
    const wrapper = mountMenu({ view: "table" });
    const labels = wrapper.findAll("button").map((button) => button.text());
    expect(labels).toContain("Show chart");
    expect(labels).not.toContain("Show table");
    expect(labels).not.toContain("Label");
    expect(labels).not.toContain("Change dimension");
  });

  it("marks the current order and reports a view toggle, a dimension change and an order choice", async () => {
    const wrapper = mountMenu({
      view: "chart",
      order: "label",
      orders: ["count", "ontology", "label"],
      canChangeDimension: true,
    });
    const radios = wrapper
      .findAll('[role="menuitemradio"]')
      .filter((button) => button.attributes("aria-checked") === "true")
      .map((button) => button.text());
    expect(radios).toContain("Label");
    expect(radios).not.toContain("Count");
    await item(wrapper, "Show table").trigger("click");
    await item(wrapper, "Change dimension").trigger("click");
    await item(wrapper, "Count").trigger("click");
    expect(wrapper.emitted("update:view")).toEqual([["table"]]);
    expect(wrapper.emitted("changeDimension")).toHaveLength(1);
    expect(wrapper.emitted("update:order")).toEqual([["count"]]);
  });

  it("lists Ontology between Count and Label when the dimension offers it", () => {
    const wrapper = mountMenu({
      view: "chart",
      order: "ontology",
      orders: ["count", "ontology", "label"],
    });
    expect(
      wrapper
        .findAll('[role="menuitemradio"]')
        .map((button) => [button.text(), button.attributes("aria-checked")])
        .slice(0, 3)
    ).toEqual([
      ["Count", "false"],
      ["Ontology", "true"],
      ["Label", "false"],
    ]);
  });
});
