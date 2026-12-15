import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import AddPanelDialog from "../../../../app/components/cube/AddPanelDialog.vue";
import type { IDimensionPath } from "../../../../app/utils/cube/dimensionNodes";
import {
  loadSamplePaths,
  SAMPLE_ROOTS,
} from "../../../../app/utils/cube/sampleCube";

let paths: IDimensionPath[];
const mounted: VueWrapper[] = [];

beforeEach(async () => {
  paths = await loadSamplePaths("Collections");
});

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

async function mountDialog(props: Record<string, unknown> = {}) {
  const wrapper = mount(AddPanelDialog, {
    props: { visible: true, rootTables: SAMPLE_ROOTS, paths, ...props },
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
  [
    ...dialog().querySelectorAll<HTMLElement>(
      "#listbox-cube-panel-root-options li"
    ),
  ]
    .find((entry) => entry.textContent?.trim() === table)!
    .click();
  await flushPromises();
};

const optionsOf = () => [
  ...dialog().querySelectorAll<HTMLElement>(
    "#listbox-cube-panel-dimension-options li"
  ),
];

const search = async (text: string) => {
  const input = dialog().querySelector<HTMLInputElement>(
    "#listbox-cube-panel-dimension-options-search"
  )!;
  input.value = text;
  input.dispatchEvent(new Event("input", { bubbles: true }));
  await flushPromises();
};

const openDimensions = async () => {
  dialog().querySelector<HTMLElement>("#cube-panel-dimension")!.click();
  await flushPromises();
};

const pick = async (label: string, typed = label) => {
  await openDimensions();
  await search(typed);
  optionsOf()
    .find((entry) => entry.querySelector("span")?.textContent === label)!
    .click();
  await flushPromises();
};

const hasDimensionList = () =>
  dialog().querySelector("#cube-panel-dimension") !== null;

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
    const toggle = dialog().querySelector("#cube-panel-root")!;
    expect(toggle.getAttribute("role")).toBe("combobox");
    expect(
      dialog().querySelector(`label[for="${toggle.id}"]`)?.textContent
    ).toContain("Root table");
    expect(
      [...dialog().querySelectorAll("#listbox-cube-panel-root-options li")].map(
        (entry) => entry.textContent?.trim()
      )
    ).toEqual(SAMPLE_ROOTS);
    expect(dialog().querySelectorAll("input[type=radio]")).toHaveLength(2);
  });

  it("closes only the picker on Escape, and keeps the dialog", async () => {
    const wrapper = await mountDialog();
    await choose("Chart");
    await chooseRoot("Collections");
    await openDimensions();
    const toggle = dialog().querySelector("#cube-panel-dimension")!;
    expect(toggle.getAttribute("aria-expanded")).toBe("true");
    dialog()
      .querySelector("#listbox-cube-panel-dimension-options-search")!
      .dispatchEvent(
        new KeyboardEvent("keydown", { key: "Escape", bubbles: true })
      );
    await flushPromises();
    expect(toggle.getAttribute("aria-expanded")).toBe("false");
    expect(wrapper.emitted("update:visible")).toBeUndefined();
  });

  it("starts again when the root table changes", async () => {
    const wrapper = await mountDialog();
    await choose("Chart");
    await chooseRoot("Collections");
    await pick("Design");
    await chooseRoot("Subpopulations");
    await wrapper.setProps({ paths });
    await pick("Status");
    expect(addButton().disabled).toBe(false);
    await press("Add panel");
    expect(wrapper.emitted("submit")).toEqual([
      ["chart", [{ rootTableId: "Subpopulations", path: ["status"] }]],
    ]);
  });

  it("moves focus to the add button after the last pick", async () => {
    await mountDialog();
    await choose("Chart");
    await chooseRoot("Collections");
    await pick("Status");
    expect(document.activeElement).toBe(addButton());
  });

  it("asks the page for the paths of the chosen root", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    await chooseRoot("Subpopulations");
    expect(wrapper.emitted("pickRoot")).toEqual([["Subpopulations"]]);
  });

  it("lists every path with its type, and finds Subpopulations › Countries by searching", async () => {
    const wrapper = await mountDialog();
    await choose("Chart");
    await chooseRoot("Collections");
    await openDimensions();
    expect(
      optionsOf().map(
        (entry) => entry.querySelector("[id$=-secondary]")?.textContent
      )
    ).toContain("ontology_array");
    await search("countr");
    expect(
      optionsOf().map((entry) => entry.querySelector("span")?.textContent)
    ).toEqual(["Countries", "Subpopulations › Countries"]);
    optionsOf()[1]!.click();
    await flushPromises();
    expect(dialog().textContent).toContain("Subpopulations › Countries");
    await press("Add panel");
    expect(wrapper.emitted("submit")).toEqual([
      [
        "chart",
        [
          {
            rootTableId: "Collections",
            path: ["subpopulations", "countries"],
          },
        ],
      ],
    ]);
  });

  it("takes one dimension for a chart and then offers no more", async () => {
    const wrapper = await mountDialog();
    expect(addButton().disabled).toBe(true);
    await choose("Chart");
    await chooseRoot("Collections");
    await pick("Status");
    expect(hasDimensionList()).toBe(false);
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
    expect(hasDimensionList()).toBe(true);
    await pick("Countries");
    expect(hasDimensionList()).toBe(false);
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

  it("shows why the paths are missing and asks again on try again", async () => {
    const wrapper = await mountDialog({ paths: null, error: "Table is busy" });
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
