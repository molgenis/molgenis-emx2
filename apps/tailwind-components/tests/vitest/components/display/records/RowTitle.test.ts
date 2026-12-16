import { mount } from "@vue/test-utils";
import { describe, expect, it, vi } from "vitest";
import RowTitle from "../../../../../app/components/display/records/RowTitle.vue";
import type { IRow } from "../../../../../../metadata-utils/src/types";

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
  template: string;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
}) {
  return mount(RowTitle, {
    props: { linkClass: "text-link", ...props },
    global,
  });
}

describe("records/RowTitle.vue", () => {
  it("opens the row through a button around the filled-in template", async () => {
    const row = { name: "Tweety", age: 2 };
    const rowClick = vi.fn();
    const wrapper = mountTitle({ row, template: "${name} (${age})", rowClick });

    await wrapper.get("button").trigger("click");

    expect(wrapper.get("button").text()).toBe("Tweety (2)");
    expect(rowClick).toHaveBeenCalledWith(row);
  });

  it("links the title when linkTo is set, also when a page listens", () => {
    const wrapper = mountTitle({
      row: { name: "Tweety" },
      template: "${name}",
      linkTo: (row) => `/records/${row.name}`,
      rowClick: vi.fn(),
    });

    expect(wrapper.get("a").attributes("href")).toBe("/records/Tweety");
    expect(wrapper.get("a").text()).toBe("Tweety");
    expect(wrapper.find("button").exists()).toBe(false);
  });

  it.each<[string, IRow]>([
    ["null", { name: null }],
    ["empty", { name: "" }],
    ["missing", {}],
  ])("renders no text, no button and no link for a %s title", (_, row) => {
    const wrapper = mountTitle({
      row,
      template: "${name}",
      rowClick: vi.fn(),
      linkTo: () => "/records/x",
    });

    expect(wrapper.text()).toBe("");
    expect(wrapper.find("button").exists()).toBe(false);
    expect(wrapper.find("a").exists()).toBe(false);
  });
});
