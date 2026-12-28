import { enableAutoUnmount, mount } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import { defineComponent, nextTick } from "vue";
import RowActions from "../../../../app/components/table/RowActions.vue";
import type { RowActionItem } from "../../../../types/types";

const hide = vi.fn();

enableAutoUnmount(afterEach);

const VDropdownStub = defineComponent({
  emits: ["update:shown", "apply-hide"],
  setup: () => ({ hide }),
  template: `
    <div>
      <slot />
      <div class="popper" tabindex="0">
        <slot name="popper" :hide="hide" />
      </div>
    </div>
  `,
});

function action(label: string): RowActionItem {
  return { label, icon: "info", onSelect: vi.fn() };
}

function mountRowActions(actions: RowActionItem[], asMenu = false) {
  hide.mockClear();
  return mount(RowActions, {
    attachTo: document.body,
    props: { actions, accessibleRowLabel: "spike", asMenu },
    global: { stubs: { VDropdown: VDropdownStub, BaseIcon: true } },
  });
}

describe("table/RowActions.vue", () => {
  it("shows no button when the row has no actions", () => {
    const wrapper = mountRowActions([]);

    expect(wrapper.findAll("button")).toHaveLength(0);
  });

  it("shows the action itself when the row has one action", async () => {
    const viewDetails = action("View details");
    const wrapper = mountRowActions([viewDetails]);

    const buttons = wrapper.findAll("button");
    expect(buttons).toHaveLength(1);
    expect(buttons[0]!.text()).toBe("View details for spike");

    await buttons[0]!.trigger("click");
    expect(viewDetails.onSelect).toHaveBeenCalledTimes(1);
  });

  it("shows a menu with the actions in the given order when the row has more actions", () => {
    const wrapper = mountRowActions([
      action("View details"),
      action("Edit"),
      action("Delete"),
    ]);

    const buttons = wrapper.findAll("button");
    expect(buttons.map((button) => button.text())).toEqual([
      "Row actions for spike",
      "View details",
      "Edit",
      "Delete",
    ]);
  });

  it("shows a menu also for one action when the table asks for a menu", () => {
    const wrapper = mountRowActions([action("Edit")], true);

    const buttons = wrapper.findAll("button");
    expect(buttons.map((button) => button.text())).toEqual([
      "Row actions for spike",
      "Edit",
    ]);
  });

  it("tells assistive technology which actions open a dialog", () => {
    const edit = { ...action("Edit"), opensDialog: true };
    const menu = mountRowActions([action("View details"), edit]);
    const [viewDetailsItem, editItem] = menu.findAll("li button");
    expect(viewDetailsItem!.attributes("aria-haspopup")).toBeUndefined();
    expect(editItem!.attributes("aria-haspopup")).toBe("dialog");

    const single = mountRowActions([edit]);
    expect(single.find("button").attributes("aria-haspopup")).toBe("dialog");
  });

  it("closes the menu and runs the action when a menu item is clicked", async () => {
    const edit = action("Edit");
    const wrapper = mountRowActions([action("View details"), edit]);

    await wrapper.findAll("li button")[1]!.trigger("click");

    expect(hide).toHaveBeenCalledTimes(1);
    expect(edit.onSelect).toHaveBeenCalledTimes(1);
  });

  it("focuses the menu button before the chosen action runs", async () => {
    const edit = action("Edit");
    const wrapper = mountRowActions([action("View details"), edit]);
    const menuButton = wrapper.findAll("button")[0]!.element;
    let focusedWhenActionRuns: Element | null = null;
    vi.mocked(edit.onSelect).mockImplementation(() => {
      focusedWhenActionRuns = document.activeElement;
    });

    await wrapper.findAll("li button")[1]!.trigger("click");

    expect(focusedWhenActionRuns).toBe(menuButton);
  });

  it("marks the menu button as expanded while the menu is open", async () => {
    const wrapper = mountRowActions([action("View details"), action("Edit")]);
    const menuButton = wrapper.findAll("button")[0]!;
    expect(menuButton.attributes("aria-expanded")).toBe("false");

    wrapper.findComponent(VDropdownStub).vm.$emit("update:shown", true);
    await nextTick();

    expect(menuButton.attributes("aria-expanded")).toBe("true");
  });

  it("moves focus back to the menu button when the menu closes from a menu item", async () => {
    const wrapper = mountRowActions([action("View details"), action("Edit")]);
    const [menuButton, menuItem] = wrapper.findAll("button");
    (menuItem!.element as HTMLElement).focus();

    wrapper.findComponent(VDropdownStub).vm.$emit("apply-hide");

    expect(document.activeElement).toBe(menuButton!.element);
  });

  it("moves focus back to the menu button when the menu closes right after it opened", async () => {
    const wrapper = mountRowActions([action("View details"), action("Edit")]);
    const menuButton = wrapper.findAll("button")[0]!;
    (wrapper.find(".popper").element as HTMLElement).focus();

    wrapper.findComponent(VDropdownStub).vm.$emit("apply-hide");

    expect(document.activeElement).toBe(menuButton.element);
  });

  it("keeps focus on the page when a click outside the menu closes it", async () => {
    const wrapper = mountRowActions([action("View details"), action("Edit")]);
    (document.activeElement as HTMLElement | null)?.blur();

    wrapper.findComponent(VDropdownStub).vm.$emit("apply-hide");

    expect(document.activeElement).toBe(document.body);
  });

  it("keeps focus that moved outside the menu when the menu closes", async () => {
    const wrapper = mountRowActions([action("View details"), action("Edit")]);
    const searchbox = document.createElement("input");
    document.body.appendChild(searchbox);
    searchbox.focus();

    wrapper.findComponent(VDropdownStub).vm.$emit("apply-hide");

    expect(document.activeElement).toBe(searchbox);
    searchbox.remove();
  });
});
