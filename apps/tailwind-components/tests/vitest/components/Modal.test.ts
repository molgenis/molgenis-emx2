import { nextTick } from "vue";
import { afterEach, describe, it, expect } from "vitest";
import { mount } from "@vue/test-utils";
import Modal from "../../../app/components/Modal.vue";

function mountModal(visible = true, slots = {}) {
  let setVisible!: (v: boolean) => void;

  const wrapper = mount(Modal, {
    props: {
      visible,
      "onUpdate:visible": (v: boolean) => setVisible(v),
    },
    slots,
    attachTo: document.body,
    global: {
      stubs: { OptionalFocusTrap: { template: "<div><slot /></div>" } },
    },
  });

  setVisible = (v: boolean) => {
    wrapper.setProps({ visible: v });
  };

  return wrapper;
}

describe("Modal stacking (Escape key)", () => {
  it("closes only the top-most modal", async () => {
    // Open first modal
    const modalA = mountModal(true);
    await nextTick();

    // Open second modal on top
    const modalB = mountModal(true);
    await nextTick();

    // Press Escape
    window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    await nextTick();

    // Top modal closes
    expect(modalB.props("visible")).toBe(false);

    // Bottom modal remains open
    expect(modalA.props("visible")).toBe(true);
  });
});

describe("Modal closed event", () => {
  afterEach(() => {
    document.body.innerHTML = "";
  });

  it("emits closed when closed with the Escape key", async () => {
    const modal = mountModal(true);
    await nextTick();

    window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    await nextTick();

    expect(modal.emitted("closed")).toHaveLength(1);
    modal.unmount();
  });

  it("emits closed when closed with the close icon", async () => {
    const modal = mountModal(true);
    await nextTick();

    document.querySelector<HTMLElement>('[aria-label="Close modal"]')!.click();
    await nextTick();

    expect(modal.props("visible")).toBe(false);
    expect(modal.emitted("closed")).toHaveLength(1);
    modal.unmount();
  });

  it("emits closed when closed with a click outside it", async () => {
    const modal = mountModal(true);
    await nextTick();

    document.querySelector<HTMLElement>("#backdrop")!.click();
    await nextTick();

    expect(modal.props("visible")).toBe(false);
    expect(modal.emitted("closed")).toHaveLength(1);
    modal.unmount();
  });

  it("emits closed when closed from the footer", async () => {
    const modal = mountModal(true, {
      footer: `<template #footer="{ hide }"><button id="footer-close" @click="hide()">Close</button></template>`,
    });
    await nextTick();

    document.querySelector<HTMLElement>("#footer-close")!.click();
    await nextTick();

    expect(modal.props("visible")).toBe(false);
    expect(modal.emitted("closed")).toHaveLength(1);
    modal.unmount();
  });
});
