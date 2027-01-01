import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import FieldsSideDialog from "../../../../app/components/fields/FieldsSideDialog.vue";

const mounted: VueWrapper[] = [];

async function open(
  props: Record<string, unknown> = {},
  slots: Record<string, string> = {}
) {
  const wrapper = mount(FieldsSideDialog, {
    props: { title: "Pick things", ...props },
    slots: {
      button: "<button data-opener>Open</button>",
      default: "<p data-content>Inside</p>",
      ...slots,
    },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  await wrapper.get("[data-opener]").trigger("click");
  await new Promise((done) => setTimeout(done, 100));
  for (let i = 0; i < 4; i++) await flushPromises();
  return wrapper;
}

const popper = () => document.querySelector(".v-popper__popper");

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
  document.body.className = "";
});

describe("FieldsSideDialog", () => {
  it("shows the title as a heading and names the region after it", async () => {
    await open();
    const region = document.querySelector("section[aria-label='Pick things']");
    expect(region).not.toBeNull();
    expect(region?.querySelector("h2")?.textContent?.trim()).toBe(
      "Pick things"
    );
    expect(region?.querySelector("[data-content]")).not.toBeNull();
  });

  it("uses one side dialogue look: left side, a third of the page wide, light", async () => {
    await open();
    const panel = popper()?.querySelector(".fixed");
    expect(panel?.className).toContain("lg:w-[33vw]");
    expect(panel?.className).toContain("bg-white");
    expect(panel?.className).toContain("h-[calc(100vh-4rem)]");
    expect(panel?.className).not.toContain("right-0");
  });

  it("is modal unless told otherwise", async () => {
    await open();
    expect(document.body.classList.contains("no-scroll")).toBe(true);
  });

  it("stays non-modal when modal is false", async () => {
    await open({ modal: false });
    expect(document.body.classList.contains("no-scroll")).toBe(false);
    expect(popper()?.classList.contains("side-modal-open")).toBe(true);
  });

  it("draws no footer without a footer slot", async () => {
    await open();
    expect(document.querySelector("[data-footer]")).toBeNull();
    expect(popper()?.querySelector(".h-modal-footer")).toBeNull();
  });

  it("draws the footer slot in the modal footer bar", async () => {
    await open({}, { footer: "<button data-footer>Apply</button>" });
    expect(
      popper()?.querySelector(".h-modal-footer [data-footer]")
    ).not.toBeNull();
  });

  it("is a full-height column: title, top slot, the list area that takes the room left, then the footer", async () => {
    await open(
      {},
      {
        top: "<p data-top>Top</p>",
        footer: "<button data-footer>Apply</button>",
      }
    );
    const section = document.querySelector("section[aria-label='Pick things']");
    expect(section?.classList).toContain("flex");
    expect(section?.classList).toContain("flex-col");
    expect(section?.classList).toContain("h-full");
    const kids = [...(section?.children ?? [])];
    expect(kids.map((kid) => kid.tagName)).toEqual(["H2", "P", "DIV"]);
    expect(kids[2]?.classList).toContain("flex-1");
    expect(kids[2]?.classList).toContain("min-h-0");
    expect(kids[2]?.querySelector("[data-content]")).not.toBeNull();
  });
});
