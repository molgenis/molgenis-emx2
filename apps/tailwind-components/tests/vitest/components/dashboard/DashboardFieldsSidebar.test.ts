import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { IColumn } from "../../../../../metadata-utils/src/types";
import DashboardFieldsSidebar from "../../../../app/components/dashboard/DashboardFieldsSidebar.vue";
import {
  toDimensionPath,
  type IFieldNode,
} from "../../../../app/utils/dashboard/dimensionNodes";

const col = (
  id: string,
  label: string,
  columnType: IColumn["columnType"],
  description?: string
): IColumn => ({ id, label, columnType, description });

const subpopulations = col("subpopulations", "Subpopulations", "REFBACK");
const events = col("events", "Events", "REF_ARRAY", "Visits and follow-ups");

const visits = col("visits", "Visits", "REF_ARRAY");
const rooms = col("rooms", "Rooms", "REF_ARRAY");

const tree: Record<string, IFieldNode[]> = {
  "": [
    col("status", "Status", "ONTOLOGY", "Where the study stands"),
    col(
      "countries",
      "Countries",
      "ONTOLOGY_ARRAY",
      "Where the data comes from"
    ),
    col("withdrawn", "Withdrawn", "BOOL"),
    subpopulations,
    events,
  ].map((column) => node([], column)),
  subpopulations: [
    node([subpopulations], col("countries", "Countries", "ONTOLOGY_ARRAY")),
    node([subpopulations], col("design", "Design", "ONTOLOGY")),
  ],
  events: [node([events], col("kind", "Kind", "ENUM")), node([events], visits)],
  "events/visits": [
    node([events, visits], col("clinic", "Clinic", "ONTOLOGY")),
    node([events, visits], rooms),
  ],
  "events/visits/rooms": [
    node([events, visits, rooms], col("windows", "Windows", "BOOL")),
  ],
};

function node(trail: IColumn[], column: IColumn): IFieldNode {
  const table = ["REFBACK", "REF_ARRAY"].includes(column.columnType);
  return {
    kind: table ? "table" : "column",
    dimension: toDimensionPath(trail, column),
  };
}

const mounted: VueWrapper[] = [];

function mountSidebar(
  load: (trail: IColumn[]) => Promise<IFieldNode[]> = async (trail) =>
    tree[trail.map((column) => column.id).join("/")] ?? []
) {
  const loader = vi.fn(load);
  const wrapper = mount(DashboardFieldsSidebar, {
    props: { rootLabel: "Collections", load: loader },
    attachTo: document.body,
  });
  mounted.push(wrapper);
  return { wrapper, loader };
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const settle = async () => {
  for (let i = 0; i < 3; i++) await flushPromises();
};

const items = (wrapper: VueWrapper) =>
  wrapper
    .findAll('[role="treeitem"]')
    .filter((item) => item.attributes("data-field-key"));

const labels = (wrapper: VueWrapper) =>
  items(wrapper).map(
    (item) =>
      `${item.attributes("aria-level")}:${item.find('[id*="-label-"]').text()}`
  );

const rowOf = (wrapper: VueWrapper, label: string, level?: number) =>
  items(wrapper).find(
    (item) =>
      item.find('[id*="-label-"]').text() === label &&
      (level === undefined || item.attributes("aria-level") === String(level))
  )!;

const press = async (element: Element, key: string) => {
  element.dispatchEvent(
    new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true })
  );
  await settle();
};

const menuItems = () =>
  [...document.querySelectorAll('[role="menu"] [role="menuitem"]')].map(
    (entry) => entry.textContent?.trim()
  );

describe("DashboardFieldsSidebar", () => {
  it("puts the search in the tree's frame, sticky, directly above the first row, with one line of help under it", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    const frame = wrapper.get("[data-fields-frame]");
    const box = frame.get('input[type="search"]');
    const first = frame.get('[role="treeitem"]');
    expect(
      box.element.compareDocumentPosition(first.element) &
        Node.DOCUMENT_POSITION_FOLLOWING
    ).toBeTruthy();
    expect(frame.get('[role="tree"]').find("input").exists()).toBe(false);
    const head = frame.get("[data-fields-search]");
    expect(head.classes()).toEqual(
      expect.arrayContaining(["sticky", "top-0", "bg-content"])
    );
    expect(head.find("input").exists()).toBe(true);
    expect(head.find("p").text()).toBe(
      "Drag a field onto the page, or use Add. Search looks three tables deep."
    );
    const tabbable = document.querySelectorAll(
      '[data-fields-frame] input, [data-fields-frame] button, [data-fields-frame] [tabindex="0"]'
    );
    expect(tabbable[0]).toBe(box.element);
  });

  it("shows a muted grip on every draggable row, always, outside the accessible name, with the grab cursor", async () => {
    const { wrapper } = mountSidebar(async () => [
      node([], col("status", "Status", "ONTOLOGY")),
      node([], col("withdrawn", "Withdrawn", "BOOL")),
    ]);
    await settle();
    const rows = items(wrapper).filter(
      (item) => item.attributes("draggable") === "true"
    );
    expect(rows.length).toBeGreaterThan(1);
    for (const row of rows) {
      const grip = row.get("[data-drag-handle]");
      expect(grip.attributes("aria-hidden")).toBe("true");
      expect(grip.classes()).toContain("text-input-description");
      expect(grip.classes().join(" ")).not.toMatch(
        /hidden|invisible|group-hover|opacity/
      );
      expect(row.classes()).toContain("cursor-grab");
      expect(row.classes()).toContain("active:cursor-grabbing");
      expect(row.classes()).not.toContain("cursor-pointer");
      const name = row.attributes("aria-labelledby")!;
      expect(row.get(`#${CSS.escape(name)}`).text()).not.toContain(
        grip.text() || "\u0000"
      );
    }
  });

  it("wraps a long label onto more lines, beside its tag, and keeps the fields in the order the loader gives them", async () => {
    const long = "Number of participants with samples";
    const number = { ...col("people", long, "NON_NEGATIVE_INT"), binned: true };
    const { wrapper } = mountSidebar(async () => [
      node([], number),
      node([], col("status", "Status", "ONTOLOGY")),
      node([], col("size", "Number of participants", "INT")),
      node([], col("when", "Start", "DATE")),
    ]);
    await settle();
    expect(labels(wrapper)).toEqual([
      "1:Collections",
      `2:${long}`,
      "2:Status",
      "2:Number of participants",
      "2:Start",
    ]);
    const label = rowOf(wrapper, long).get('[id*="-label-"]');
    expect(label.classes()).not.toContain("truncate");
    expect(label.classes()).toContain("break-words");
    expect(label.classes()).not.toContain("break-all");
    expect(label.element.parentElement!.classList).toContain("flex-wrap");
    expect(rowOf(wrapper, long).text()).toContain("non_negative_int");
  });

  it("shows the root table opened and its columns, and loads a branch only when it opens", async () => {
    const { wrapper, loader } = mountSidebar();
    await settle();
    expect(wrapper.find('[role="tree"]').exists()).toBe(true);
    expect(labels(wrapper)).toEqual([
      "1:Collections",
      "2:Status",
      "2:Countries",
      "2:Withdrawn",
      "2:Subpopulations",
      "2:Events",
    ]);
    expect(rowOf(wrapper, "Collections").attributes("aria-expanded")).toBe(
      "true"
    );
    expect(rowOf(wrapper, "Subpopulations").attributes("aria-expanded")).toBe(
      "false"
    );
    expect(
      rowOf(wrapper, "Status").attributes("aria-expanded")
    ).toBeUndefined();
    expect(loader.mock.calls).toEqual([[[]]]);

    await rowOf(wrapper, "Subpopulations").trigger("click");
    await settle();
    expect(loader).toHaveBeenCalledTimes(2);
    expect(loader.mock.calls[1]![0].map((column) => column.id)).toEqual([
      "subpopulations",
    ]);
    expect(rowOf(wrapper, "Subpopulations").attributes("aria-expanded")).toBe(
      "true"
    );
    expect(labels(wrapper).slice(5)).toEqual([
      "3:Countries",
      "3:Design",
      "2:Events",
    ]);
  });

  it("names a row by its label, describes it by its description and tags its type", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    const status = rowOf(wrapper, "Status");
    const description = wrapper.find(
      `#${CSS.escape(status.attributes("aria-describedby")!)}`
    );
    expect(description.text()).toBe("Where the study stands");
    expect(status.text()).toContain("ontology");
    expect(rowOf(wrapper, "Withdrawn").text()).toContain("bool");
    expect(rowOf(wrapper, "Events").text()).toContain("ref_array");
  });

  it("moves with the arrow keys and opens a branch with Enter or the right arrow", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    expect(rowOf(wrapper, "Collections").attributes("tabindex")).toBe("0");
    expect(rowOf(wrapper, "Status").attributes("tabindex")).toBe("-1");
    await press(rowOf(wrapper, "Collections").element, "ArrowDown");
    expect(document.activeElement).toBe(rowOf(wrapper, "Status").element);
    expect(rowOf(wrapper, "Status").attributes("tabindex")).toBe("0");

    await press(rowOf(wrapper, "Subpopulations").element, "Enter");
    expect(rowOf(wrapper, "Subpopulations").attributes("aria-expanded")).toBe(
      "true"
    );
    await press(rowOf(wrapper, "Subpopulations").element, "ArrowRight");
    expect(document.activeElement).toBe(rowOf(wrapper, "Countries", 3).element);
    await press(rowOf(wrapper, "Countries", 3).element, "ArrowLeft");
    expect(document.activeElement).toBe(
      rowOf(wrapper, "Subpopulations").element
    );
    await press(rowOf(wrapper, "Subpopulations").element, "ArrowLeft");
    expect(rowOf(wrapper, "Subpopulations").attributes("aria-expanded")).toBe(
      "false"
    );
  });

  it("searches label and description in the levels loaded, opening the ancestors of a match", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    await rowOf(wrapper, "Subpopulations").trigger("click");
    await settle();
    await wrapper.find('input[type="search"]').setValue("countr");
    expect(labels(wrapper)).toEqual([
      "1:Collections",
      "2:Countries",
      "2:Subpopulations",
      "3:Countries",
    ]);
    await wrapper.find('input[type="search"]').setValue("");
    await rowOf(wrapper, "Subpopulations").trigger("click");
    expect(rowOf(wrapper, "Subpopulations").attributes("aria-expanded")).toBe(
      "false"
    );
    await wrapper.find('input[type="search"]').setValue("design");
    expect(labels(wrapper)).toEqual([
      "1:Collections",
      "2:Subpopulations",
      "3:Design",
    ]);
    expect(rowOf(wrapper, "Subpopulations").attributes("aria-expanded")).toBe(
      "true"
    );
    await wrapper.find('input[type="search"]').setValue("follow-ups");
    expect(labels(wrapper)).toEqual(["1:Collections", "2:Events"]);
    await wrapper.find('input[type="search"]').setValue("nothing like it");
    await settle();
    expect(labels(wrapper)).toEqual(["1:Collections"]);
    expect(wrapper.text()).toContain("No field matches");
  });

  it("finds a column in a level never opened, up to three tables deep, and one on the fourth table only after it opens", async () => {
    const { wrapper, loader } = mountSidebar();
    await settle();
    const box = () => wrapper.find('input[type="search"]');
    await box().setValue("clinic");
    await settle();
    expect(labels(wrapper)).toEqual([
      "1:Collections",
      "2:Events",
      "3:Visits",
      "4:Clinic",
    ]);
    expect(rowOf(wrapper, "Events").attributes("aria-expanded")).toBe("true");
    await box().setValue("kind");
    await settle();
    expect(labels(wrapper)).toEqual(["1:Collections", "2:Events", "3:Kind"]);

    await box().setValue("windows");
    await settle();
    expect(labels(wrapper)).toEqual(["1:Collections"]);
    expect(wrapper.text()).toContain("No field matches");

    await box().setValue("");
    for (const [label, level] of [
      ["Events", 2],
      ["Visits", 3],
      ["Rooms", 4],
    ] as const) {
      await rowOf(wrapper, label, level).trigger("click");
      await settle();
    }
    await box().setValue("windows");
    expect(labels(wrapper)).toContain("5:Windows");

    const asked = loader.mock.calls.map(([trail]) =>
      trail.map((column) => column.id).join("/")
    );
    expect(new Set(asked).size).toBe(asked.length);
    expect(asked.filter((trail) => trail.split("/").length > 2)).toEqual([
      "events/visits/rooms",
    ]);
  });

  it("ends each open branch with how many loaded fields the search hid, and shows them of that branch only", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    const box = () => wrapper.find('input[type="search"]');
    const lines = () =>
      wrapper
        .findAll("[data-hidden-line]")
        .map((line) => line.find("span").text());
    await box().setValue("countr");
    await settle();
    expect(lines()).toEqual([
      "1 field hidden by search",
      "3 fields hidden by search",
    ]);
    expect(labels(wrapper)).not.toContain("3:Design");
    const show = wrapper.findAll("[data-hidden-line] button")[0]!;
    expect(show.text()).toBe("(show)");
    await show.trigger("click");
    expect(labels(wrapper)).toContain("3:Design");
    expect(labels(wrapper)).not.toContain("2:Status");
    expect(lines()).toEqual(["3 fields hidden by search"]);
    expect(wrapper.find('[role="status"]').text()).toBe(
      "Showing all fields of Subpopulations"
    );

    await box().setValue("countri");
    await settle();
    expect(lines()).toEqual([
      "1 field hidden by search",
      "3 fields hidden by search",
    ]);
    await box().setValue("");
    expect(lines()).toEqual([]);
  });

  it("says while the unopened levels load", async () => {
    const releases: (() => void)[] = [];
    const { wrapper } = mountSidebar(async (trail) => {
      if (trail.length === 1) {
        await new Promise<void>((done) => releases.push(done));
      }
      return tree[trail.map((column) => column.id).join("/")] ?? [];
    });
    await settle();
    await wrapper.find('input[type="search"]').setValue("clinic");
    await settle();
    expect(wrapper.find('[role="status"]').text()).toContain("Loading");
    expect(wrapper.text()).not.toContain("No field matches");
    releases.forEach((release) => release());
    await settle();
    expect(wrapper.find('[role="status"]').text()).toBe("");
  });

  it("opens the Add menu from Enter on a column, takes the choice with the keyboard and returns focus", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    await press(rowOf(wrapper, "Status").element, "Enter");
    expect(menuItems()).toEqual(["Chart", "Pivot table"]);
    expect(document.activeElement?.textContent?.trim()).toBe("Chart");
    await press(document.activeElement!, "ArrowDown");
    (document.activeElement as HTMLElement).click();
    await settle();
    const [added] = wrapper.emitted("add")!;
    expect((added![0] as IFieldNode).dimension.value).toBe("status");
    expect(added![1]).toBe("pivot");
    expect(menuItems()).toEqual([]);
    expect(document.activeElement?.getAttribute("aria-label")).toBe(
      "Add Status"
    );
  });

  it("offers a count tile for a table, and closes the menu on Escape", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    const add = rowOf(wrapper, "Subpopulations").find("[data-field-add]");
    expect(add.attributes("aria-haspopup")).toBe("menu");
    expect(add.attributes("aria-expanded")).toBe("false");
    await add.trigger("click");
    await settle();
    expect(menuItems()).toEqual(["Count tile"]);
    expect(add.attributes("aria-expanded")).toBe("true");
    await press(document.activeElement!, "Escape");
    expect(menuItems()).toEqual([]);
    expect(document.activeElement).toBe(add.element);
    expect(wrapper.emitted("add")).toBeUndefined();
  });

  it("collapses with a button that says so, and opens again", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    const hide = wrapper.find("button[aria-controls]");
    expect(hide.attributes("aria-expanded")).toBe("true");
    expect(hide.text()).toContain("Hide field list");
    await hide.trigger("click");
    expect(hide.attributes("aria-expanded")).toBe("false");
    expect(hide.text()).toContain("Show field list");
    expect(wrapper.find("#dashboard-fields-panel").isVisible()).toBe(false);
  });

  it("emits the node on dragstart and a dragEnd at the end", async () => {
    const { wrapper } = mountSidebar();
    await settle();
    const row = rowOf(wrapper, "Subpopulations");
    expect(row.attributes("draggable")).toBe("true");
    await row.trigger("dragstart");
    await row.trigger("dragend");
    const [[started]] = wrapper.emitted("dragStart")! as [[IFieldNode]];
    expect(started.kind).toBe("table");
    expect(started.dimension.value).toBe("subpopulations");
    expect(wrapper.emitted("dragEnd")).toHaveLength(1);
  });

  it("says when a level fails to load and loads it again on Try again", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    let calls = 0;
    const { wrapper } = mountSidebar(async (trail) => {
      if (trail.length === 1 && ++calls === 1) throw new Error("busy");
      return tree[trail.map((column) => column.id).join("/")] ?? [];
    });
    await settle();
    await rowOf(wrapper, "Subpopulations").trigger("click");
    await settle();
    const retry = wrapper
      .findAll("button")
      .find((button) => button.text() === "Try again")!;
    expect(retry.exists()).toBe(true);
    await retry.trigger("click");
    await settle();
    expect(labels(wrapper)).toContain("3:Design");
    vi.restoreAllMocks();
  });
});
