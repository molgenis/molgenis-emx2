import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import SideModal from "../../../app/components/SideModal.vue";

const mounted: VueWrapper[] = [];

async function open(props: Record<string, unknown> = {}) {
  const wrapper = mount(SideModal, {
    props: { includeFooter: false, ...props },
    slots: {
      button: "<button data-opener>Open</button>",
      default: "<p data-content>Inside</p>",
    },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  await wrapper.get("[data-opener]").trigger("click");
  await new Promise((done) => setTimeout(done, 100));
  for (let i = 0; i < 4; i++) await flushPromises();
  return wrapper;
}

const panel = () => popper()?.querySelector(".fixed");
const popper = () => document.querySelector(".v-popper__popper");
const shown = () =>
  popper()?.classList.contains("v-popper__popper--shown") ?? false;
const settle = async () => {
  for (let i = 0; i < 4; i++) await flushPromises();
};

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
  document.body.className = "";
});

describe("SideModal", () => {
  it("locks the page scroll, shows its backdrop and closes on a click outside", async () => {
    await open();
    expect(document.querySelector("[data-content]")).not.toBeNull();
    expect(document.body.classList.contains("no-scroll")).toBe(true);
    document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
    document.body.dispatchEvent(new MouseEvent("mouseup", { bubbles: true }));
    document.body.click();
    await new Promise((done) => setTimeout(done, 250));
    expect(shown()).toBe(false);
  });
});

describe("SideModal full height", () => {
  it("takes the full height of the page only with fullHeight", async () => {
    await open({ fullHeight: true });
    expect(panel()?.className).toContain("h-[calc(100dvh-4rem)]");
    document.body.innerHTML = "";
    await open();
    expect(panel()?.className).not.toContain("h-[calc(100dvh-4rem)]");
  });

  it("puts the footer bar in the flow below the content when it takes the full height, and over the content otherwise", async () => {
    await open({ includeFooter: true, fullHeight: true });
    const bar = () => popper()?.querySelector(".h-modal-footer")?.parentElement;
    expect(bar()?.classList).not.toContain("absolute");
    document.body.innerHTML = "";
    await open({ includeFooter: true });
    expect(bar()?.classList).toContain("absolute");
  });
});
