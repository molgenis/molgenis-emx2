import { mount } from "@vue/test-utils";
import { describe, expect, it, vi } from "vitest";
import RowTitle from "../../../../../app/components/display/records/RowTitle.vue";
import type { IColumn, IRow } from "../../../../../../metadata-utils/src/types";

const nameColumn: IColumn = {
  id: "name",
  label: "Name",
  columnType: "STRING",
};

const ownerColumn: IColumn = {
  id: "owner",
  label: "Owner",
  columnType: "REF",
  refTableId: "Owner",
  refSchemaId: "test-schema",
  refLabelDefault: "${name}",
};

const global = {
  stubs: {
    NuxtLink: {
      props: ["to"],
      template: '<a :href="to"><slot /></a>',
    },
  },
};

function mountTitle(props: {
  row: IRow;
  column: IColumn;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
}) {
  return mount(RowTitle, {
    props: { linkClass: "text-link", ...props },
    global,
  });
}

describe("records/RowTitle.vue", () => {
  it("opens the row through a button around a text title", async () => {
    const row = { name: "Tweety" };
    const rowClick = vi.fn();
    const wrapper = mountTitle({ row, column: nameColumn, rowClick });

    await wrapper.get("button").trigger("click");

    expect(wrapper.get("button").text()).toBe("Tweety");
    expect(rowClick).toHaveBeenCalledWith(row);
  });

  it("links a text title when linkTo is set, also when a page listens", () => {
    const wrapper = mountTitle({
      row: { name: "Tweety" },
      column: nameColumn,
      linkTo: (row) => `/records/${row.name}`,
      rowClick: vi.fn(),
    });

    expect(wrapper.get("a").attributes("href")).toBe("/records/Tweety");
    expect(wrapper.find("button").exists()).toBe(false);
  });

  it("keeps the own button of a reference title, never a button inside a button", async () => {
    const rowClick = vi.fn();
    const wrapper = mountTitle({
      row: { owner: { name: "Alice" } },
      column: ownerColumn,
      rowClick,
      linkTo: () => "/records/x",
    });

    expect(wrapper.findAll("button")).toHaveLength(1);
    expect(wrapper.find("a").exists()).toBe(false);
    await wrapper.get("button").trigger("click");
    expect(rowClick).not.toHaveBeenCalled();
    expect(wrapper.emitted("valueClick")?.[0]?.[0]).toMatchObject({
      metadata: { id: "owner" },
      data: { name: "Alice" },
    });
  });

  it.each([null, ""])(
    "renders no button and no link for an empty title (%j)",
    (name) => {
      const wrapper = mountTitle({
        row: { name },
        column: nameColumn,
        rowClick: vi.fn(),
        linkTo: () => "/records/x",
      });

      expect(wrapper.find("button").exists()).toBe(false);
      expect(wrapper.find("a").exists()).toBe(false);
    }
  );
});
