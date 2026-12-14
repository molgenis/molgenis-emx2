import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import AddPanelDialog from "../../../../app/components/cube/AddPanelDialog.vue";
import type { IDimensionNode } from "../../../../app/utils/cube/dimensionNodes";
import {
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
  });

  it("asks the page for the tree of the chosen root", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    await choose("Subpopulations");
    expect(wrapper.emitted("pickRoot")).toEqual([["Subpopulations"]]);
  });

  it("takes one dimension for a chart and then offers no more", async () => {
    const wrapper = await mountDialog();
    expect(addButton().disabled).toBe(true);
    await choose("Chart");
    await choose("Collections");
    await press("Status");
    expect(hasButton("Design")).toBe(false);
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
    await choose("Collections");
    await press("Design");
    expect(hasButton("Countries")).toBe(true);
    await press("Countries");
    expect(hasButton("Status")).toBe(false);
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
    await choose("Collections");
    await press("Design");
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
    await press("Design");
    await press("Change");
    expect(wrapper.emitted("submit")).toEqual([
      ["chart", [{ rootTableId: "Collections", path: ["design"] }]],
    ]);
  });

  it("shows why the tree is missing and asks again on try again", async () => {
    const wrapper = await mountDialog({ nodes: null, error: "Table is busy" });
    await choose("Chart");
    await choose("Collections");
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
