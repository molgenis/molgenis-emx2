import { afterEach, describe, it, expect, vi } from "vitest";
import { enableAutoUnmount, mount } from "@vue/test-utils";
import CartPanel from "../../../../app/components/variableGrid/CartPanel.vue";
import CartButton from "../../../../app/components/variableGrid/CartButton.vue";
import VariablePanel from "../../../../app/components/variableGrid/VariablePanel.vue";
import { cellKey } from "../../../../app/utils/variableGrid/cellKey";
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
];
const selection = new Set(
  ["1A", "2A"].map((collectionEvent) =>
    cellKey({ variable: { table: "T", name: "bmi" }, collectionEvent })
  )
);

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

function mountCart(sel: ReadonlySet<string> = selection) {
  return mount(CartPanel, {
    props: {
      show: true,
      selection: sel,
      variables,
      topics,
      collectionEvents: ["1A", "2A"],
    },
    attachTo: document.body,
  });
}

describe("CartPanel", () => {
  it("groups the selection by topic with a count badge", async () => {
    mountCart();
    const dialog = await openDialog();
    expect(dialog.querySelector("h2")?.textContent).toContain("2");
    expect(
      [...dialog.querySelectorAll("h3")].map((h) => h.textContent?.trim())
    ).toEqual(["Diet", "Anthropometry"]);
  });

  it("emits the removal of one cell", async () => {
    const wrapper = mountCart();
    const dialog = await openDialog();
    button(dialog, "1A").click();
    expect(wrapper.emitted("remove")).toEqual([
      [[{ variable: { table: "T", name: "bmi" }, collectionEvent: "1A" }]],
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

  it("emits clear and keeps Request disabled", async () => {
    const wrapper = mountCart();
    const dialog = await openDialog();
    button(dialog, "Clear").click();
    expect(wrapper.emitted("clear")).toHaveLength(1);
    expect(button(dialog, "Request").disabled).toBe(true);
  });

  it("tells an empty cart what to do", async () => {
    mountCart(new Set());
    const dialog = await openDialog();
    expect(dialog.textContent).toContain("Nothing selected yet");
  });
});

describe("CartButton", () => {
  it("names the button with the count", () => {
    const wrapper = mount(CartButton, { props: { count: 7 } });
    expect(wrapper.find("button").text()).toBe("Cart 7");
  });
});

describe("VariablePanel", () => {
  it("shows the variable with a link to its page", async () => {
    mount(VariablePanel, {
      props: {
        show: true,
        variable: variables[0],
        variableUrl: "/catalogue/variables/bmi",
      },
      attachTo: document.body,
    });
    const dialog = await openDialog();
    for (const expected of [
      "Body mass index",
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
});
