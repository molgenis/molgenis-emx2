import { afterEach, describe, it, expect, vi } from "vitest";
import { enableAutoUnmount, mount } from "@vue/test-utils";
import CartPanel from "../../../../app/components/variableGrid/CartPanel.vue";
import VariablePanel from "../../../../app/components/variableGrid/VariablePanel.vue";
import { cellKey } from "../../../../app/utils/variableGrid/rows";
import type { IGridVariable, ITopic } from "../../../../types/variableGrid";

enableAutoUnmount(afterEach);
afterEach(() => {
  document.body.innerHTML = "";
});

const topics: ITopic[] = [{ name: "Diet" }, { name: "Anthropometry" }];
const variables: IGridVariable[] = [
  {
    table: { name: "T" },
    name: "bmi",
    label: "Body mass index",
    keywords: [{ name: "Anthropometry" }, { name: "Diet" }],
    description: "Weight over height squared.",
    originalLanguageDescription: "Gewicht gedeeld door lengte in het kwadraat.",
    permittedValues: [{ value: "1", label: "Low" }],
    instruments: [{ name: "Physical exam" }],
  },
  { table: { name: "T" }, name: "fruit", keywords: [{ name: "Diet" }] },
  { table: { name: "T" }, name: "veg", keywords: [{ name: "Diet" }] },
];
const cell = (name: string, collectionEvent: string) =>
  cellKey({ variable: { table: "T", name }, collectionEvent });
const selection = new Set([
  cell("bmi", "1A"),
  cell("bmi", "2A"),
  cell("fruit", "1A"),
  cell("veg", "2A"),
]);

async function openDialog(): Promise<Element> {
  return vi.waitFor(() => {
    const dialog = document.body.querySelector('[role="dialog"]');
    expect(dialog).not.toBeNull();
    return dialog!;
  });
}

function button(dialog: Element, text: string): HTMLButtonElement {
  return [...dialog.querySelectorAll("button")].find((b) =>
    b.textContent?.includes(text)
  )!;
}

function nameOf(dialog: Element): string | null | undefined {
  const id = dialog.getAttribute("aria-labelledby");
  return document.getElementById(id!)?.textContent;
}

function mountCart(
  sel: ReadonlySet<string> = selection,
  filters?: { label: string; values: string[] }[]
) {
  return mount(CartPanel, {
    props: {
      visible: true,
      selection: sel,
      variables,
      topics,
      collectionEvents: ["1A", "2A"],
      filters,
    },
    attachTo: document.body,
  });
}

describe("CartPanel", () => {
  it("lists the filters chosen in the sidebar", async () => {
    mountCart(selection, [
      { label: "Sex", values: ["Female"] },
      { label: "Subpopulation", values: ["GWAS", "UGLI"] },
    ]);
    const dialog = await openDialog();
    const terms = [...dialog.querySelectorAll("dt")].map((t) =>
      t.textContent?.trim()
    );
    const values = [...dialog.querySelectorAll("dd")].map((d) =>
      d.textContent?.trim()
    );
    expect(terms).toEqual(["Sex", "Subpopulation"]);
    expect(values).toEqual(["Female", "GWAS, UGLI"]);
  });

  it("is named Cart, counts the variables and events and groups them by topic", async () => {
    mountCart();
    const dialog = await openDialog();
    expect(nameOf(dialog)).toBe("Cart");
    expect(dialog.textContent).toContain(
      "Selected 3 variables from 2 collection events"
    );
    expect(
      [...dialog.querySelectorAll("h3")].map((h) => h.textContent?.trim())
    ).toEqual(["Diet", "Anthropometry"]);
  });

  it("emits the removal of one cell", async () => {
    const wrapper = mountCart();
    const dialog = await openDialog();
    button(dialog, "1A").click();
    expect(wrapper.emitted("remove")).toEqual([
      [[{ variable: { table: "T", name: "fruit" }, collectionEvent: "1A" }]],
    ]);
  });

  it("emits the removal of every cell of a variable", async () => {
    const wrapper = mountCart();
    const dialog = await openDialog();
    button(dialog, "Remove bmi from the cart").click();
    expect(wrapper.emitted("remove")?.[0]?.[0]).toEqual([
      { variable: { table: "T", name: "bmi" }, collectionEvent: "1A" },
      { variable: { table: "T", name: "bmi" }, collectionEvent: "2A" },
    ]);
  });

  it("emits clear and keeps Request disabled in the footer", async () => {
    const wrapper = mountCart();
    const dialog = await openDialog();
    button(dialog, "Clear").click();
    expect(wrapper.emitted("clear")).toHaveLength(1);
    const request = button(dialog, "Sign in to request");
    expect(request.disabled).toBe(true);
    expect(request.closest("footer")).not.toBeNull();
  });

  it("tells an empty cart what to do", async () => {
    mountCart(new Set());
    const dialog = await openDialog();
    expect(dialog.textContent).toContain("Nothing selected yet");
  });

  it("closes through the visible model", async () => {
    const wrapper = mountCart();
    const dialog = await openDialog();
    const close = dialog.querySelector<HTMLButtonElement>(
      '[aria-label="Close modal"]'
    );
    close?.click();
    expect(wrapper.emitted("update:visible")).toEqual([[false]]);
  });
});

describe("VariablePanel", () => {
  it("is named after the variable and shows its details and page link", async () => {
    mount(VariablePanel, {
      props: {
        visible: true,
        variable: variables[0],
        variableUrl: "/catalogue/variables/bmi",
      },
      attachTo: document.body,
    });
    const dialog = await openDialog();
    expect(nameOf(dialog)).toBe("Body mass index");
    for (const expected of [
      "Weight over height squared.",
      "Gewicht gedeeld",
      "1: Low",
      "Physical exam",
      "Anthropometry, Diet",
    ]) {
      expect(dialog.textContent).toContain(expected);
    }
    expect(dialog.querySelector("a")?.getAttribute("href")).toBe(
      "/catalogue/variables/bmi"
    );
  });

  it("closes on Escape although a hidden panel is mounted after it", async () => {
    const panel = mount(VariablePanel, {
      props: { visible: true, variable: variables[0] },
      attachTo: document.body,
    });
    mount(CartPanel, {
      props: {
        visible: false,
        selection,
        variables,
        topics,
        collectionEvents: ["1A", "2A"],
      },
      attachTo: document.body,
    });
    await openDialog();
    window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    expect(panel.emitted("update:visible")).toEqual([[false]]);
  });

  describe("for a parent variable", () => {
    const subvariables: IGridVariable[] = [1, 2, 3].map((n) => ({
      table: { name: "T" },
      name: `bp_${n}`,
      label: `Blood pressure measurement ${n}`,
      keywords: [],
      parentVariable: { name: "blood_pressure", label: "Blood pressure" },
    }));
    const mountParent = (props = {}) =>
      mount(VariablePanel, {
        props: {
          visible: true,
          parent: { name: "blood_pressure", label: "Blood pressure" },
          subvariables,
          ...props,
        },
        attachTo: document.body,
      });

    it("shows its label and name and lists every subvariable in order with label and name", async () => {
      mountParent();
      const dialog = await openDialog();
      expect(nameOf(dialog)).toBe("Blood pressure");
      expect(dialog.textContent).toContain("blood_pressure");
      const items = [...dialog.querySelectorAll("li button")].map((b) =>
        [...b.querySelectorAll("span")].map((span) => span.textContent)
      );
      expect(items).toEqual(subvariables.map((v) => [v.label, v.name]));
    });

    it("emits the subvariable when it is clicked", async () => {
      const panel = mountParent();
      const dialog = await openDialog();
      button(dialog, "Blood pressure measurement 2").click();
      expect(panel.emitted("select")).toEqual([[subvariables[1]]]);
    });

    it("offers a way back to the parent from a subvariable and emits back", async () => {
      const panel = mount(VariablePanel, {
        props: {
          visible: true,
          variable: subvariables[0],
          backTo: "Blood pressure",
        },
        attachTo: document.body,
      });
      const dialog = await openDialog();
      expect(nameOf(dialog)).toBe("Blood pressure measurement 1");
      button(dialog, "Back to Blood pressure").click();
      expect(panel.emitted("back")).toEqual([[]]);
    });
  });
});
