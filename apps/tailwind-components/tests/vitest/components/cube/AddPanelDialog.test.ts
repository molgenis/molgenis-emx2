import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import AddPanelDialog from "../../../../app/components/cube/AddPanelDialog.vue";
import type { IDimensionNode } from "../../../../app/utils/cube/dimensionNodes";
import {
  loadSampleChildren,
  loadSampleRoot,
  SAMPLE_ROOTS,
} from "../../../../app/utils/cube/sampleCube";

let nodes: IDimensionNode[];
const mounted: VueWrapper[] = [];

beforeEach(async () => {
  nodes = await loadSampleRoot("Collections");
});

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

async function mountDialog(props: Record<string, unknown> = {}) {
  const wrapper = mount(AddPanelDialog, {
    props: { visible: true, rootTables: SAMPLE_ROOTS, nodes, ...props },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  for (let i = 0; i < 3; i++) await flushPromises();
  return wrapper;
}

const dialog = () => document.querySelector('[role="dialog"]')!;

const press = async (label: string) => {
  const button = [...dialog().querySelectorAll("button")]
    .filter((entry) => entry.textContent?.trim() === label)
    .at(-1)!;
  button.click();
  await flushPromises();
};

const choose = async (label: string) => {
  [...dialog().querySelectorAll("label")]
    .find((entry) => entry.textContent?.trim() === label)!
    .querySelector("input")!
    .click();
  await flushPromises();
};

const chooseRoot = async (table: string) => {
  const select = dialog().querySelector<HTMLSelectElement>("select")!;
  select.value = table;
  select.dispatchEvent(new Event("change"));
  await flushPromises();
};

const pick = async (label: string) => {
  await press("Pick a dimension");
  await press(label);
};

const hasButton = (label: string) =>
  [...dialog().querySelectorAll("button")].some(
    (entry) => entry.textContent?.trim() === label
  );

const addButton = () =>
  [...dialog().querySelectorAll("button")].find(
    (entry) => entry.textContent?.trim() === "Add panel"
  )!;

describe("AddPanelDialog", () => {
  it("is a labelled modal dialog that asks for type, then root table", async () => {
    await mountDialog();
    expect(dialog().getAttribute("aria-modal")).toBe("true");
    expect(dialog().textContent).toContain("Panel type");
    expect(dialog().textContent).not.toContain("Root table");
    await choose("Chart");
    expect(dialog().textContent).toContain("Root table");
    const select = dialog().querySelector("select")!;
    expect(select.id).toBe("cube-panel-root");
    expect(
      dialog().querySelector(`label[for="${select.id}"]`)?.textContent
    ).toContain("Root table");
    expect(
      [...select.options].filter((o) => !o.disabled).map((o) => o.value)
    ).toEqual(SAMPLE_ROOTS);
    expect(dialog().querySelectorAll("input[type=radio]")).toHaveLength(2);
  });

  it("picks a dimension below a ref through the drill-in picker", async () => {
    const wrapper = await mountDialog();
    await choose("Chart");
    await chooseRoot("Collections");
    await press("Pick a dimension");
    await press("Subpopulations");
    expect(wrapper.emitted("expand")).toEqual([
      ["Collections", ["subpopulations"]],
    ]);
    const ref = nodes.find((node) => node.id === "subpopulations")!;
    if (ref.kind !== "navigation") throw new Error("expected a ref");
    const children = await loadSampleChildren(ref);
    await wrapper.setProps({
      nodes: nodes.map((node) => (node === ref ? { ...ref, children } : node)),
    });
    await press("Countries");
    await press("Add panel");
    expect(wrapper.emitted("submit")).toEqual([
      [
        "chart",
        [{ rootTableId: "Collections", path: ["subpopulations", "countries"] }],
      ],
    ]);
  });

  it("asks the page for the tree of the chosen root", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    await chooseRoot("Subpopulations");
    expect(wrapper.emitted("pickRoot")).toEqual([["Subpopulations"]]);
  });

  it("takes one dimension for a chart and then offers no more", async () => {
    const wrapper = await mountDialog();
    expect(addButton().disabled).toBe(true);
    await choose("Chart");
    await chooseRoot("Collections");
    await pick("Status");
    expect(hasButton("Pick a dimension")).toBe(false);
    expect(addButton().disabled).toBe(false);
    await press("Add panel");
    expect(wrapper.emitted("submit")).toEqual([
      ["chart", [{ rootTableId: "Collections", path: ["status"] }]],
    ]);
    expect(wrapper.emitted("update:visible")).toEqual([[false]]);
  });

  it("takes rows and then an optional column dimension for a pivot table", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    await chooseRoot("Collections");
    await pick("Design");
    expect(hasButton("Pick a dimension")).toBe(true);
    await pick("Countries");
    expect(hasButton("Pick a dimension")).toBe(false);
    await press("Add panel");
    expect(wrapper.emitted("submit")).toEqual([
      [
        "pivot",
        [
          { rootTableId: "Collections", path: ["design"] },
          { rootTableId: "Collections", path: ["countries"] },
        ],
      ],
    ]);
  });

  it("lets a pivot table go ahead with rows only", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    await chooseRoot("Collections");
    await pick("Design");
    await press("Add panel");
    expect(wrapper.emitted("submit")).toEqual([
      ["pivot", [{ rootTableId: "Collections", path: ["design"] }]],
    ]);
  });

  it("skips type and root when it changes the dimension of a panel", async () => {
    const wrapper = await mountDialog({
      change: { kind: "chart", rootTableId: "Collections" },
    });
    expect(dialog().textContent).not.toContain("Panel type");
    expect(dialog().textContent).not.toContain("Root table");
    expect(wrapper.emitted("pickRoot")).toEqual([["Collections"]]);
    await pick("Design");
    await press("Change");
    expect(wrapper.emitted("submit")).toEqual([
      ["chart", [{ rootTableId: "Collections", path: ["design"] }]],
    ]);
  });

  it("shows why the tree is missing and asks again on try again", async () => {
    const wrapper = await mountDialog({ nodes: null, error: "Table is busy" });
    await choose("Chart");
    await chooseRoot("Collections");
    expect(dialog().querySelector("[role=alert]")?.textContent).toContain(
      "Table is busy"
    );
    await press("Try again");
    expect(wrapper.emitted("pickRoot")).toEqual([
      ["Collections"],
      ["Collections"],
    ]);
  });
});
