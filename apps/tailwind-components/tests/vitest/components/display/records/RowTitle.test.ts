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
  text: string;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
}) {
  return mount(RowTitle, {
    props: { row, linkClass: "text-link", ...props },
    global,
  });
}

const row = { name: "Tweety" };

describe("records/RowTitle.vue", () => {
  it("opens the row through a button around its text", async () => {
    const rowClick = vi.fn();
    const wrapper = mountTitle({ text: "Tweety", rowClick });

    await wrapper.get("button").trigger("click");

    expect(wrapper.get("button").text()).toBe("Tweety");
    expect(rowClick).toHaveBeenCalledWith(row);
  });

  it("links the title when linkTo is set, also when a page listens", () => {
    const wrapper = mountTitle({
      text: "Tweety",
      linkTo: (linked) => `/records/${linked.name}`,
      rowClick: vi.fn(),
    });

    expect(wrapper.get("a").attributes("href")).toBe("/records/Tweety");
    expect(wrapper.get("a").text()).toBe("Tweety");
    expect(wrapper.find("button").exists()).toBe(false);
  });

  it("renders no button and no link for an empty title", () => {
    const wrapper = mountTitle({
      text: "",
      rowClick: vi.fn(),
      linkTo: () => "/records/x",
    });

    expect(wrapper.text()).toBe("");
    expect(wrapper.find("button").exists()).toBe(false);
    expect(wrapper.find("a").exists()).toBe(false);
  });
});
