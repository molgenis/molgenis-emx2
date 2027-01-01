import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import PanelSettingsDialog from "../../../../app/components/dashboard/PanelSettingsDialog.vue";
import type { IColumn } from "../../../../../metadata-utils/src/types";
import {
  toDimensionPath,
  type IDimensionPath,
} from "../../../../app/utils/dashboard/dimensionNodes";
import {
  loadSampleFields,
  loadSamplePaths,
  sampleQuery,
} from "../../../../app/utils/dashboard/sampleGroupBy";
import type { IDashboardPanel } from "../../../../types/dashboard";

type ChartPanel = Extract<IDashboardPanel, { kind: "chart" }>;
type PivotPanel = Extract<IDashboardPanel, { kind: "pivot" }>;

const chart = (over: Partial<ChartPanel> = {}): ChartPanel => ({
  id: "p2",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  order: "count",
  selected: ["Active"],
  layout: { height: 4, width: 1 },
  ...over,
});

const pivot = (over: Partial<PivotPanel> = {}): PivotPanel => ({
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }],
  columns: { path: ["countries"] },
  order: "count",
  selected: { rows: [], columns: [] },
  layout: { height: 4, width: 2 },
  ...over,
});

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
  const wrapper = mount(PanelSettingsDialog, {
    props: {
      visible: true,
      root: "Collections",
      rootLabel: "Collections",
      paths,
      loadFields: (trail: IColumn[]) => loadSampleFields("Collections", trail),
      query: sampleQuery,
      cohort: () => undefined,
      panelId: "p9",
      total: 3,
      position: 0,
      ...props,
    },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  for (let i = 0; i < 4; i++) await flushPromises();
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

const hasButton = (label: string) =>
  [...dialog().querySelectorAll("button")].some(
    (entry) => entry.textContent?.trim() === label
  );

const choose = async (label: string) => {
  [...dialog().querySelectorAll("label")]
    .find((entry) => entry.textContent?.trim() === label)!
    .querySelector("input")!
    .click();
  await flushPromises();
};

const rows = () => [
  ...dialog().querySelectorAll<HTMLElement>(
    '[role="treeitem"][data-field-key]'
  ),
];

const rowLabel = (row: Element) =>
  row.querySelector('[id*="-label-"]')?.textContent?.trim();

const treeRow = (label: string, level: number) =>
  rows().find(
    (row) =>
      row.getAttribute("aria-level") === String(level) &&
      rowLabel(row) === label
  );

const search = async (text: string) => {
  const input = dialog().querySelector<HTMLInputElement>(
    'section input[type="search"]'
  )!;
  input.value = text;
  input.dispatchEvent(new Event("input", { bubbles: true }));
  for (let i = 0; i < 6; i++) await flushPromises();
};

const pick = async (breadcrumb: string, slot?: string) => {
  if (slot) {
    dialog().querySelector<HTMLElement>(`button#${slot}`)!.click();
    await flushPromises();
  }
  const parts = breadcrumb.split(" › ");
  for (const [index, part] of parts.entries()) {
    const row = treeRow(part, index + 2) ?? treeRow(part, 1);
    if (!row) throw new Error(`No tree row ${part}`);
    if (
      index === parts.length - 1 ||
      row.getAttribute("aria-expanded") === "false"
    ) {
      row.click();
      for (let i = 0; i < 4; i++) await flushPromises();
    }
  }
};

const shownValue = (id: string) =>
  dialog().querySelector(`button#${id} span.truncate`)?.textContent?.trim();

const hasDimensionList = () => dialog().querySelector('[role="tree"]') !== null;

const listed = () => rows().map(rowLabel);

const checked = () =>
  rows()
    .filter((row) => row.getAttribute("aria-selected") === "true")
    .map(rowLabel);

const applyButton = (label = "Add panel") =>
  [...dialog().querySelectorAll("button")].find(
    (entry) => entry.textContent?.trim() === label
  )!;

const field = (name: string) =>
  dialog().querySelector<HTMLSelectElement>(`#dashboard-panel-${name}`);

const optionTexts = (name: string) =>
  [...(field(name)?.querySelectorAll("option") ?? [])]
    .filter((option) => !option.disabled)
    .map((option) => option.textContent?.trim());

const setField = async (name: string, label: string) => {
  const select = field(name)!;
  select.value = label;
  select.dispatchEvent(new Event("change", { bubbles: true }));
  await flushPromises();
};

const preview = () => dialog().querySelector("[aria-label='Preview']");

describe("PanelSettingsDialog in add mode", () => {
  it("is a labelled modal dialog that asks for the type, and not for a root table", async () => {
    await mountDialog();
    expect(dialog().getAttribute("aria-modal")).toBe("true");
    expect(dialog().textContent).toContain("Panel type");
    expect(dialog().textContent).not.toContain("Root table");
    expect(dialog().querySelectorAll("input[type=radio]")).toHaveLength(3);
    await choose("Chart");
    expect(hasDimensionList()).toBe(true);
  });

  it("fills the screen but for a margin", async () => {
    await mountDialog();
    const box = dialog().querySelector(".bg-modal")!;
    expect(box.classList).toContain("w-[95vw]");
    expect(box.classList).toContain("h-[95vh]");
  });

  it("starts again when the panel type changes, and applies one new panel at the end", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    await pick("Design", "dashboard-panel-row-0");
    await choose("Chart");
    expect(applyButton().disabled).toBe(true);
    await pick("Status");
    await press("Add panel");
    expect(wrapper.emitted("apply")).toEqual([
      [chart({ id: "p9", selected: [] }), 3],
    ]);
    expect(wrapper.emitted("update:visible")).toEqual([[false]]);
  });

  it("shows the dimension as a labelled tree that searches three tables deep, and updates the preview at once", async () => {
    const wrapper = await mountDialog();
    await choose("Chart");
    expect(dialog().querySelector("h3")?.textContent).toContain("Dimension");
    expect(
      dialog().querySelector("#dashboard-panel-dimension")?.getAttribute("role")
    ).toBe("tree");
    expect(checked()).toEqual([]);
    expect(listed()).toContain("Subpopulations");
    expect(treeRow("Countries", 3)).toBeUndefined();
    await search("countr");
    expect(
      rows().map((row) => `${row.getAttribute("aria-level")}:${rowLabel(row)}`)
    ).toEqual([
      "1:Collections",
      "2:Countries",
      "2:Subpopulations",
      "3:Countries",
    ]);
    expect(preview()).toBeNull();
    treeRow("Countries", 3)!.click();
    await flushPromises();
    expect(checked()).toEqual(["Countries"]);
    expect(treeRow("Countries", 3)!.getAttribute("aria-selected")).toBe("true");
    expect(preview()).not.toBeNull();
    expect(hasButton("Change")).toBe(false);
    await press("Add panel");
    expect(wrapper.emitted("apply")?.[0]?.[0]).toMatchObject({
      kind: "chart",
      dimension: { path: ["subpopulations", "countries"] },
    });
  });

  it("picks a column from the keyboard with Enter", async () => {
    const wrapper = await mountDialog();
    await choose("Chart");
    treeRow("Status", 2)!.dispatchEvent(
      new KeyboardEvent("keydown", { key: "Enter", bubbles: true })
    );
    await flushPromises();
    expect(checked()).toEqual(["Status"]);
    await press("Add panel");
    expect(wrapper.emitted("apply")?.[0]?.[0]).toMatchObject({
      dimension: { path: ["status"] },
    });
  });

  it("picks a column more than three tables deep, and Apply carries its path", async () => {
    const link = (id: string): IColumn => ({
      id,
      label: id,
      columnType: "REF_ARRAY",
      refSchemaId: "demo",
      refTableId: id,
    });
    const chain = [link("events"), link("visits"), link("rooms")];
    const design: IColumn = {
      id: "design",
      label: "Design",
      columnType: "ONTOLOGY",
    };
    const wrapper = await mountDialog({
      loadFields: async (trail: IColumn[]) =>
        trail.length < 3
          ? [
              {
                kind: "table",
                dimension: toDimensionPath(trail, chain[trail.length]!),
              },
            ]
          : [{ kind: "column", dimension: toDimensionPath(trail, design) }],
    });
    await choose("Chart");
    await pick("events › visits › rooms › Design");
    expect(checked()).toEqual(["Design"]);
    expect(preview()).not.toBeNull();
    await press("Add panel");
    expect(wrapper.emitted("apply")?.[0]?.[0]).toMatchObject({
      kind: "chart",
      dimension: { path: ["events", "visits", "rooms", "design"] },
    });
  });

  it("takes one select per row level and one optional column select for a pivot table", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    expect(shownValue("dashboard-panel-row-0")).toBe("Pick a row dimension");
    expect(hasButton("Remove row level 1")).toBe(false);
    expect(preview()).toBeNull();
    await pick("Design", "dashboard-panel-row-0");
    expect(preview()).not.toBeNull();
    await pick("Countries", "dashboard-panel-column");
    await press("Add panel");
    expect(wrapper.emitted("apply")).toEqual([[pivot({ id: "p9" }), 3]]);
  });

  it("picks into the slot that is active, and shows that slot's pick as selected", async () => {
    await mountDialog();
    await choose("Pivot table");
    await pick("Design", "dashboard-panel-row-0");
    await pick("Countries", "dashboard-panel-column");
    expect(shownValue("dashboard-panel-row-0")).toBe("Design");
    expect(shownValue("dashboard-panel-column")).toBe("Countries");
    expect(checked()).toEqual(["Countries"]);
    dialog()
      .querySelector<HTMLElement>("button#dashboard-panel-row-0")!
      .click();
    await flushPromises();
    expect(checked()).toEqual(["Design"]);
    expect(
      dialog()
        .querySelector("button#dashboard-panel-row-0")!
        .getAttribute("aria-pressed")
    ).toBe("true");
  });

  it("adds up to three row levels, hides the options other levels hold, and removes a level while two or more remain", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    await pick("Design", "dashboard-panel-row-0");
    await press("Add row level");
    expect(treeRow("Design", 2)!.getAttribute("aria-disabled")).toBe("true");
    expect(treeRow("Status", 2)!.getAttribute("aria-disabled")).toBeNull();
    await pick("Status", "dashboard-panel-row-1");
    await press("Add row level");
    await pick("Countries", "dashboard-panel-row-2");
    expect(hasButton("Add row level")).toBe(false);
    await press("Remove row level 2");
    expect(shownValue("dashboard-panel-row-1")).toBe("Countries");
    expect(hasButton("Add row level")).toBe(true);
    await press("Add panel");
    expect(wrapper.emitted("apply")?.[0]?.[0]).toMatchObject({
      kind: "pivot",
      rows: [{ path: ["design"] }, { path: ["countries"] }],
    });
    expect(
      (wrapper.emitted("apply")?.[0]?.[0] as { columns?: unknown }).columns
    ).toBeUndefined();
  });

  it("clears the column dimension with its own button", async () => {
    const wrapper = await mountDialog();
    await choose("Pivot table");
    await pick("Design", "dashboard-panel-row-0");
    expect(hasButton("Clear column")).toBe(false);
    await pick("Countries", "dashboard-panel-column");
    await press("Clear column");
    expect(shownValue("dashboard-panel-column")).toBe("No column dimension");
    await press("Add panel");
    expect(wrapper.emitted("apply")?.[0]?.[0]).not.toHaveProperty("columns");
  });

  it("shows why the paths are missing and asks again on try again", async () => {
    const wrapper = await mountDialog({ paths: null, error: "Table is busy" });
    await choose("Chart");
    expect(dialog().querySelector("[role=alert]")?.textContent).toContain(
      "Table is busy"
    );
    await press("Try again");
    expect(wrapper.emitted("retry")).toHaveLength(1);
  });

  it("offers a count tile on the root or on a table the dimension paths pass through, with 1 row and 1 column", async () => {
    const wrapper = await mountDialog();
    await choose("Count tile");
    expect(listed()).toEqual(["Collections", "Subpopulations"]);
    await pick("Subpopulations");
    await press("Add panel");
    expect(wrapper.emitted("apply")).toEqual([
      [
        {
          id: "p9",
          kind: "count",
          path: ["subpopulations"],
          layout: { height: 1, width: 1 },
        },
        3,
      ],
    ]);
  });

  it("adds a count tile on the root with an empty path", async () => {
    const wrapper = await mountDialog();
    await choose("Count tile");
    await pick("Collections");
    await press("Add panel");
    expect(wrapper.emitted("apply")?.[0]?.[0]).toMatchObject({
      kind: "count",
      path: [],
    });
  });

  it("offers the root as the only table when no dimension path exists, and still tells a chart there is nothing to pick", async () => {
    await mountDialog({ paths: [], loadFields: async () => [] });
    await choose("Chart");
    expect(dialog().textContent).toContain("No dimensions to pick here");
    await choose("Count tile");
    expect(dialog().textContent).not.toContain("No dimensions to pick here");
    expect(listed()).toEqual(["Collections"]);
  });

  it("says table and not dimension for a count tile", async () => {
    await mountDialog();
    await choose("Count tile");
    expect(dialog().querySelector("section")?.getAttribute("aria-label")).toBe(
      "Table"
    );
    expect(dialog().querySelector("h3")?.textContent).toContain("Table");
    expect(dialog().textContent).not.toContain("dimension");
  });

  it("has no Remove panel button, and no settings before a dimension is picked", async () => {
    await mountDialog();
    await choose("Chart");
    expect(hasButton("Remove panel")).toBe(false);
    expect(field("order")).toBeNull();
    expect(preview()).toBeNull();
  });

  it("offers the settings of the kind once a dimension is picked, with the kind's default size and the last position", async () => {
    await mountDialog();
    await choose("Chart");
    await pick("Status");
    expect(optionTexts("order")).toEqual(["Count", "Label"]);
    expect(optionTexts("view")).toEqual(["Chart", "Table"]);
    expect(optionTexts("height")).toEqual([
      "1 row",
      "2 rows",
      "3 rows",
      "4 rows",
    ]);
    expect(optionTexts("width")).toEqual([
      "1 column",
      "2 columns",
      "3 columns",
    ]);
    expect(optionTexts("position")).toEqual([
      "1 of 4",
      "2 of 4",
      "3 of 4",
      "4 of 4",
    ]);
    expect(field("height")!.value).toBe("4 rows");
    expect(field("width")!.value).toBe("1 column");
    expect(field("position")!.value).toBe("4 of 4");
  });

  it("gives a count tile no order and no view", async () => {
    await mountDialog();
    await choose("Count tile");
    await pick("Subpopulations");
    expect(field("order")).toBeNull();
    expect(field("view")).toBeNull();
    expect(field("height")!.value).toBe("1 row");
    expect(optionTexts("height")).toEqual([
      "1 row",
      "2 rows",
      "3 rows",
      "4 rows",
    ]);
  });

  it("gives a pivot table an order but no view", async () => {
    await mountDialog();
    await choose("Pivot table");
    await pick("Design", "dashboard-panel-row-0");
    expect(field("order")).not.toBeNull();
    expect(field("view")).toBeNull();
    expect(field("width")!.value).toBe("2 columns");
  });
});

describe("PanelSettingsDialog in edit mode", () => {
  const edit = (panel: IDashboardPanel = chart(), extra = {}) =>
    mountDialog({ panel, panelId: panel.id, position: 1, ...extra });

  it("has no panel type, shows the panel's settings and the Remove panel button", async () => {
    await edit();
    expect(dialog().textContent).not.toContain("Panel type");
    expect(dialog().textContent).toContain("Status");
    expect(field("order")!.value).toBe("Count");
    expect(field("view")!.value).toBe("Chart");
    expect(field("height")!.value).toBe("4 rows");
    expect(field("width")!.value).toBe("1 column");
    expect(field("position")!.value).toBe("2 of 3");
    expect(optionTexts("position")).toEqual(["1 of 3", "2 of 3", "3 of 3"]);
    expect(hasButton("Remove panel")).toBe(true);
    expect(hasButton("Apply")).toBe(true);
  });

  it("applies every change in one event, and keeps the selection of an unchanged dimension", async () => {
    const wrapper = await edit();
    await setField("order", "Label");
    await setField("view", "Table");
    await setField("height", "2 rows");
    await setField("width", "3 columns");
    await setField("position", "3 of 3");
    expect(wrapper.emitted("apply")).toBeUndefined();
    await press("Apply");
    expect(wrapper.emitted("apply")).toEqual([
      [
        chart({
          order: "label",
          view: "table",
          layout: { height: 2, width: 3 },
        }),
        2,
      ],
    ]);
    expect(wrapper.emitted("update:visible")).toEqual([[false]]);
  });

  it("changes nothing when it is cancelled", async () => {
    const wrapper = await edit();
    await setField("width", "3 columns");
    await press("Cancel");
    expect(wrapper.emitted("apply")).toBeUndefined();
    expect(wrapper.emitted("remove")).toBeUndefined();
    expect(wrapper.emitted("update:visible")).toEqual([[false]]);
  });

  it("starts from the panel again when it is opened a second time", async () => {
    const wrapper = await edit();
    await setField("width", "3 columns");
    await wrapper.setProps({ visible: false });
    await wrapper.setProps({ visible: true });
    await flushPromises();
    expect(field("width")!.value).toBe("1 column");
  });

  it("shows the preview of the draft with the real panel, and only the draft changes", async () => {
    const wrapper = await edit();
    expect(preview()!.querySelector("h3")?.textContent?.trim()).toBe(
      "Count of collections grouped by Status"
    );
    expect(preview()!.querySelector("table")).toBeNull();
    await setField("view", "Table");
    expect(preview()!.querySelector("table")).not.toBeNull();
    await setField("width", "3 columns");
    expect(
      preview()!.querySelector<HTMLElement>("[data-preview-box]")!.style.width
    ).toBe("1112px");
    expect(wrapper.emitted("apply")).toBeUndefined();
  });

  it("gives the preview the pixel size the panel has on the page grid, a row being 11rem, and no more columns than the grid has", async () => {
    const grid = { columns: 2, columnWidth: 300, gap: 16, rowHeight: 176 };
    await edit(chart(), { grid });
    const box = () =>
      preview()!.querySelector<HTMLElement>("[data-preview-box]")!;
    const size = () => [box().style.width, box().style.height];
    expect(size()).toEqual(["300px", "752px"]);
    await setField("width", "2 columns");
    await setField("height", "2 rows");
    expect(size()).toEqual(["616px", "368px"]);
    await setField("height", "1 row");
    expect(size()).toEqual(["616px", "176px"]);
    await setField("width", "3 columns");
    expect(box().style.width).toBe("616px");
  });

  it("previews a count tile and a pivot table with their own panel", async () => {
    await edit(pivot());
    expect(preview()!.querySelector("h3")?.textContent).toContain(
      "Design, Countries"
    );
    mounted.splice(0).forEach((wrapper) => wrapper.unmount());
    document.body.innerHTML = "";
    await edit({
      id: "p2",
      kind: "count",
      path: ["subpopulations"],
      layout: { height: 2, width: 1 },
    });
    expect(preview()!.querySelector("h3")?.textContent?.trim()).toBe(
      "Subpopulations"
    );
  });

  it("shows the loaded groups in the preview, and keeps the query in a section of its own beside it", async () => {
    await edit(chart({ view: "chart", selected: [] }));
    expect(
      preview()!.querySelectorAll("g[data-group], g.rect-group").length
    ).toBeGreaterThan(0);
    expect(preview()!.textContent).toContain("Total: 60");
    expect(preview()!.textContent).not.toContain("Show query");
    const query = dialog().querySelector("[aria-label='Query']")!;
    expect(preview()!.contains(query)).toBe(false);
    expect(
      [...query.querySelectorAll("button")].map((b) => b.textContent?.trim())
    ).toContain("Show query");
    (
      [...query.querySelectorAll("button")].find(
        (b) => b.textContent?.trim() === "Show query"
      ) as HTMLElement
    ).click();
    await flushPromises();
    expect(query.querySelector("[data-query]")?.textContent).toContain(
      "Collections_groupBy"
    );
  });

  it("draws the preview into its own chart when the page shows the same panel", async () => {
    const page = document.createElement("div");
    page.innerHTML = '<svg id="dashboard-chart-p2"></svg>';
    document.body.appendChild(page);
    await edit(chart({ view: "chart", selected: [] }));
    expect(
      preview()!.querySelectorAll("g[data-group], g.rect-group").length
    ).toBeGreaterThan(0);
    expect(page.querySelectorAll("g").length).toBe(0);
  });

  it("offers no order and no view to a count tile", async () => {
    await edit({
      id: "p2",
      kind: "count",
      path: [],
      layout: { height: 2, width: 1 },
    });
    expect(field("order")).toBeNull();
    expect(field("view")).toBeNull();
    expect(field("height")!.value).toBe("2 rows");
  });

  it("edits a pivot table with the same selects: the current levels and column show, a pick updates the preview at once, and Apply is one event", async () => {
    const wrapper = await edit(pivot());
    expect(shownValue("dashboard-panel-row-0")).toBe("Design");
    expect(shownValue("dashboard-panel-column")).toBe("Countries");
    expect(field("view")).toBeNull();
    await pick("Status", "dashboard-panel-row-0");
    expect(preview()!.querySelector("h3")?.textContent).toContain(
      "Status, Countries"
    );
    await press("Clear column");
    expect(preview()!.querySelector("h3")?.textContent).not.toContain(
      "Countries"
    );
    expect(wrapper.emitted("apply")).toBeUndefined();
    await setField("order", "Label");
    await press("Apply");
    expect(wrapper.emitted("apply")).toHaveLength(1);
    expect(wrapper.emitted("apply")?.[0]?.[0]).toMatchObject({
      kind: "pivot",
      rows: [{ path: ["status"] }],
      order: "label",
    });
  });

  it("holds hide empty rows and columns as a checkbox, stored on the panel, and off for a new pivot", async () => {
    const wrapper = await edit(pivot());
    const box = () =>
      dialog().querySelector<HTMLInputElement>("#dashboard-panel-hide-empty")!;
    expect(box().checked).toBe(false);
    expect(
      dialog().querySelector("label[for='dashboard-panel-hide-empty']")
        ?.textContent
    ).toContain("Hide empty rows and columns");
    box().click();
    await flushPromises();
    await press("Apply");
    expect(wrapper.emitted("apply")).toEqual([[pivot({ hideEmpty: true }), 1]]);
  });

  it("starts the box checked for a pivot that hides empty ones, and drops the field when it is cleared", async () => {
    const wrapper = await edit(pivot({ hideEmpty: true }));
    const box = dialog().querySelector<HTMLInputElement>(
      "#dashboard-panel-hide-empty"
    )!;
    expect(box.checked).toBe(true);
    box.click();
    await flushPromises();
    await press("Apply");
    expect(wrapper.emitted("apply")?.[0]?.[0]).not.toHaveProperty("hideEmpty");
  });

  it("offers the box for a pivot only", async () => {
    await edit(chart());
    expect(dialog().querySelector("#dashboard-panel-hide-empty")).toBeNull();
  });

  it("keeps the pivot unchanged on Apply when no select was touched", async () => {
    const wrapper = await edit(pivot());
    await setField("order", "Label");
    await press("Apply");
    expect(wrapper.emitted("apply")).toEqual([[pivot({ order: "label" }), 1]]);
  });

  it("drops the selection and resets the order when another dimension is picked, and keeps the size", async () => {
    const wrapper = await edit(
      chart({ order: "label", layout: { height: 2, width: 3 } })
    );
    expect(checked()).toEqual(["Status"]);
    await pick("Design");
    await press("Apply");
    expect(wrapper.emitted("apply")).toEqual([
      [
        chart({
          dimension: { path: ["design"] },
          selected: [],
          layout: { height: 2, width: 3 },
        }),
        1,
      ],
    ]);
  });

  it("shows the picker open with the current pick selected, no Change button, and the preview follows a pick at once", async () => {
    await edit(chart());
    expect(hasButton("Change")).toBe(false);
    expect(checked()).toEqual(["Status"]);
    expect(preview()!.querySelector("h3")?.textContent?.trim()).toBe(
      "Count of collections grouped by Status"
    );
    await pick("Design");
    expect(checked()).toEqual(["Design"]);
    expect(preview()!.querySelector("h3")?.textContent?.trim()).toBe(
      "Count of collections grouped by Design"
    );
  });

  it("never shows an order the panel does not offer: a pivot on an order that went away shows the default", async () => {
    await edit(
      pivot({
        rows: [{ path: ["status"] }],
        columns: undefined,
        order: "ontology",
      })
    );
    expect(field("order")!.value).toBe("Count");
    expect(field("order")!.selectedOptions[0]?.textContent?.trim()).toBe(
      "Count"
    );
  });

  it("changes the table of a count tile through the same picker", async () => {
    const wrapper = await edit({
      id: "p2",
      kind: "count",
      path: [],
      layout: { height: 2, width: 1 },
    });
    expect(checked()).toEqual(["Collections"]);
    await pick("Subpopulations");
    await press("Apply");
    expect(wrapper.emitted("apply")?.[0]?.[0]).toMatchObject({
      kind: "count",
      path: ["subpopulations"],
    });
  });

  it("still offers the size, the position and Remove when the dimension did not load", async () => {
    const wrapper = await edit(chart({ dimension: { path: ["status", "x"] } }));
    expect(field("order")).toBeNull();
    expect(preview()).toBeNull();
    expect(hasDimensionList()).toBe(false);
    expect(hasButton("Remove panel")).toBe(true);
    await setField("width", "2 columns");
    await press("Apply");
    expect(wrapper.emitted("apply")?.[0]?.[0]).toMatchObject({
      dimension: { path: ["status", "x"] },
      layout: { height: 4, width: 2 },
    });
  });

  it("removes the panel and closes", async () => {
    const wrapper = await edit();
    await press("Remove panel");
    expect(wrapper.emitted("remove")).toEqual([[]]);
    expect(wrapper.emitted("apply")).toBeUndefined();
    expect(wrapper.emitted("update:visible")).toEqual([[false]]);
  });
});
