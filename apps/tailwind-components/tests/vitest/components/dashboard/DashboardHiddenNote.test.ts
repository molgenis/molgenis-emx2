import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import DashboardHiddenNote from "../../../../app/components/dashboard/DashboardHiddenNote.vue";

const mounted: VueWrapper[] = [];
const flat = (text: string) => text.replace(/\s+/g, " ").trim();

const counting =
  (all: number, shown: number) =>
  async (text: string): Promise<unknown> => ({
    Collections_groupBy: [{ _count: text.includes("_is_null") ? shown : all }],
  });

function mountNote(query: (text: string) => Promise<unknown>): VueWrapper {
  const wrapper = mount(DashboardHiddenNote, {
    props: {
      root: "Collections",
      rootLabel: "Collections",
      title: "Count of collections grouped by Design",
      baseFilter: undefined,
      filter: { design: { _is_null: false } },
      query,
    },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  return wrapper;
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

describe("DashboardHiddenNote", () => {
  it("says how many records the hidden <empty> holds, with a real button that names the panel", async () => {
    const wrapper = mountNote(counting(102, 7));
    await flushPromises();

    expect(flat(wrapper.get("[data-hidden-note]").text())).toBe(
      "95 collections with <empty> hidden (show)"
    );
    const button = wrapper.get("button");
    expect(button.attributes("type")).toBe("button");
    expect(button.attributes("aria-label")).toBe(
      "Show <empty> in Count of collections grouped by Design"
    );
    await button.trigger("click");
    expect(wrapper.emitted("show")).toHaveLength(1);
  });

  it("shows no line when nothing is hidden", async () => {
    const wrapper = mountNote(counting(102, 102));
    await flushPromises();

    expect(wrapper.find("[data-hidden-note]").exists()).toBe(false);
    expect(wrapper.find("button").exists()).toBe(false);
  });
});
