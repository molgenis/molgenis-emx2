import { flushPromises, mount } from "@vue/test-utils";
import { beforeEach, describe, expect, it } from "vitest";
import { reactive } from "vue";
import PartsRecord from "../../../../app/components/form/PartsRecord.vue";
import type { IRow } from "../../../../../metadata-utils/src/types";
import { settingsTables } from "../../fixtures/settingsDefinition";

describe("PartsRecord with a nested list", () => {
  let values: IRow;
  let wrapper: ReturnType<typeof mount<typeof PartsRecord>>;

  beforeEach(async () => {
    values = reactive({
      menu: [
        { label: "Tables" },
        { label: "Links", submenu: [{ label: "Docs" }] },
      ],
    });
    wrapper = mount(PartsRecord, {
      props: {
        table: settingsTables[0]!,
        tables: settingsTables,
        values,
        errors: { "menu[1].submenu[0].label": "label is taken" },
      },
    });
    await flushPromises();
  });

  const button = (name: string) =>
    wrapper.findAll("button").find((found) => found.text() === name)!;
  const inputValue = (id: string) =>
    (wrapper.find(`#${id}`).element as HTMLInputElement).value;
  const labels = (list: unknown) => (list as IRow[]).map((item) => item.label);

  it("draws a submenu inside a submenu item and shows the error at its path", () => {
    expect(inputValue("setting-menu-1-submenu-0-label-input")).toEqual("Docs");
    expect(wrapper.find("#setting-menu-1-submenu-0-label").text()).toContain(
      "label is taken"
    );
  });

  it("moves an item and keeps each input with its item", async () => {
    await button("Move Links up").trigger("click");

    expect(labels(values.menu)).toEqual(["Links", "Tables"]);
    expect(inputValue("setting-menu-0-label-input")).toEqual("Links");
    expect(inputValue("setting-menu-0-submenu-0-label-input")).toEqual("Docs");
  });

  it("adds to and removes from a nested list", async () => {
    await button("Add item to Submenu of Links").trigger("click");
    await button("Remove Docs").trigger("click");

    const links = (values.menu as IRow[])[1]!;
    expect(links.submenu).toHaveLength(1);
    expect(labels(links.submenu)).not.toContain("Docs");
  });

  it("folds items, but opens a new item and an item with an error", async () => {
    const toggle = (name: string) => button(name).attributes("aria-expanded");

    expect(toggle("Tables")).toEqual("false");
    expect(toggle("Links")).toEqual("true");
    expect(toggle("Docs")).toEqual("true");

    await button("Add item to Menu").trigger("click");
    expect(toggle("Menu item 3")).toEqual("true");

    await button("Tables").trigger("click");
    expect(toggle("Tables")).toEqual("true");
  });
});
