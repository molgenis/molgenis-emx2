import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import RowControls from "../../../../../app/components/table/control/RowControls.vue";

function mountMenu(numberOfSelectedRows: number) {
  return mount(
    {
      components: { RowControls },
      props: ["numberOfSelectedRows"],
      template: `<ul><RowControls
        variant="menu"
        :numberOfSelectedRows="numberOfSelectedRows"
        :allRowsSelected="false"
        :canUpdate="true"
        :canDelete="true"
        :canModifySelection="true"
        :showViewDetails="true"
      /></ul>`,
    },
    { props: { numberOfSelectedRows } }
  );
}

function menuButton(wrapper: ReturnType<typeof mountMenu>, label: string) {
  return wrapper.findAll("button").find((button) => button.text() === label)!;
}

describe("table/control/RowControls.vue (menu variant)", () => {
  it("renders the toolbar's actions as menu items", () => {
    const wrapper = mountMenu(1);

    expect(wrapper.findAll("button").map((button) => button.text())).toEqual([
      "All on this page",
      "None",
      "Drafts",
      "Delete selection",
      "Edit selection",
      "View details",
    ]);
  });

  it("disables single-row actions unless exactly one row is selected", () => {
    const wrapper = mountMenu(2);

    expect(
      menuButton(wrapper, "Delete selection").attributes("disabled")
    ).toBeUndefined();
    expect(
      menuButton(wrapper, "Edit selection").attributes("disabled")
    ).toBeDefined();
    expect(
      menuButton(wrapper, "View details").attributes("disabled")
    ).toBeDefined();
  });

  it("emits the row action of a clicked item", async () => {
    const wrapper = mountMenu(1);

    await menuButton(wrapper, "Drafts").trigger("click");

    expect(wrapper.findComponent(RowControls).emitted("rowAction")).toEqual([
      [{ action: "select-drafts" }],
    ]);
  });
});
