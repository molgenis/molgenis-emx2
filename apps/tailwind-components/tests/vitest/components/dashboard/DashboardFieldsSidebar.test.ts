import {
  DOMWrapper,
  flushPromises,
  mount,
  type VueWrapper,
} from "@vue/test-utils";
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
  const host = mount(DashboardFieldsSidebar, {
    props: { rootLabel: "Collections", load: loader },
    attachTo: document.body,
  });
  mounted.push(host);
  return { host, wrapper: new DOMWrapper(document.body), loader };
}

async function openDialog(host: VueWrapper) {
  await host.get("[data-fields-open]").trigger("click");
  await new Promise((done) => setTimeout(done, 100));
  await settle();
}

async function mountOpen(
  load?: Parameters<typeof mountSidebar>[0]
): Promise<ReturnType<typeof mountSidebar>> {
  const mountedSidebar = mountSidebar(load);
  await openDialog(mountedSidebar.host);
  return mountedSidebar;
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const settle = async () => {
  for (let i = 0; i < 3; i++) await flushPromises();
};

const items = (wrapper: DOMWrapper<HTMLElement>) =>
  wrapper
    .findAll('[role="treeitem"]')
    .filter((item) => item.attributes("data-field-key"));

const labels = (wrapper: DOMWrapper<HTMLElement>) =>
  items(wrapper).map(
    (item) =>
      `${item.attributes("aria-level")}:${item.find('[id*="-label-"]').text()}`
  );

const rowOf = (
  wrapper: DOMWrapper<HTMLElement>,
  label: string,
  level?: number
) =>
  items(wrapper).find(
    (item) =>
      item.find('[id*="-label-"]').text() === label &&
      (level === undefined || item.attributes("aria-level") === String(level))
  )!;

const popperShown = () =>
  document
    .querySelector(".v-popper__popper")
    ?.classList.contains("v-popper__popper--shown") ?? false;

const afterFrame = async () => {
  await new Promise((done) => requestAnimationFrame(() => done(null)));
  await new Promise((done) => setTimeout(done, 250));
  await settle();
};

const press = async (element: Element, key: string) => {
  element.dispatchEvent(
    new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true })
  );
  await settle();
};

describe("DashboardFieldsSidebar", () => {
  it("puts the search in the tree's frame as the sticky first row, with its help in the placeholder", async () => {
    const { wrapper } = await mountOpen();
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
    expect(frame.classes()).toContain("flex-1");
    expect(frame.classes()).toContain("min-h-0");
    expect(frame.classes().join(" ")).not.toContain("max-h-");
    expect(head.classes()).toContain("border-b-theme");
    expect(head.classes()).not.toContain("border-theme");
    expect(head.classes()).not.toContain("px-2");
    expect(head.classes()).not.toContain("py-1");
    expect(head.get("div").classes()).not.toContain("border");
    expect(head.find("p").exists()).toBe(false);
    expect(box.attributes("placeholder")).toBe(
      "Search fields, three tables deep"
    );
    expect(head.find("label.sr-only").text()).toBe("Search fields");
    const tabbable = document.querySelectorAll(
      '[data-fields-frame] input, [data-fields-frame] button, [data-fields-frame] [tabindex="0"]'
    );
    expect(tabbable[0]).toBe(box.element);
  });

  it("shows no grip on a draggable row, and keeps the grab cursor", async () => {
    const { wrapper } = await mountOpen(async () => [
      node([], col("status", "Status", "ONTOLOGY")),
      node([], col("withdrawn", "Withdrawn", "BOOL")),
    ]);
    await settle();
    const rows = items(wrapper).filter(
      (item) => item.attributes("draggable") === "true"
    );
    expect(rows.length).toBeGreaterThan(1);
    for (const row of rows) {
      expect(row.find("[data-drag-handle]").exists()).toBe(false);
      expect(row.classes()).toContain("cursor-grab");
      expect(row.classes()).toContain("active:cursor-grabbing");
    }
  });

  it("shows a move icon in a button named for its field, visible on hover or focus on a mouse device and always on touch, and renders no Add menu", async () => {
    const { wrapper } = await mountOpen(async () => [
      node([], col("status", "Status", "ONTOLOGY")),
    ]);
    await settle();
    const add = rowOf(wrapper, "Status").get("[data-field-add]");
    expect(add.element.tagName).toBe("BUTTON");
    expect(add.attributes("aria-label")).toBe("Add Status to the dashboard");
    expect(add.attributes("aria-haspopup")).toBeUndefined();
    expect(add.get("span").classes()).toContain("sr-only");
    expect(add.classes()).toContain("w-button-tiny");
    expect(add.find("svg").exists()).toBe(true);
    const classes = add.element.parentElement!.className;
    const mouse = "[@media(hover:hover)_and_(pointer:fine)]";
    expect(classes).toContain(`${mouse}:opacity-0`);
    expect(classes).toContain(`${mouse}:group-hover/row:opacity-100`);
    expect(classes).toContain(`${mouse}:group-focus-within/row:opacity-100`);
    expect(classes).not.toMatch(/(^|\s)(hidden|invisible)(\s|$)/);
    await add.trigger("click");
    await settle();
    expect(
      document.querySelector('[role="menu"], [data-field-menu]')
    ).toBeNull();
  });

  it("adds the field from a tap on the move icon, and closes the dialogue", async () => {
    const { wrapper, host } = await mountOpen();
    await settle();
    await rowOf(wrapper, "Status").get("[data-field-add]").trigger("click");
    await settle();
    const [added] = host.emitted("add")![0]!;
    expect((added as IFieldNode).dimension.value).toBe("status");
    expect(host.emitted("add")![0]).toHaveLength(1);
    await afterFrame();
    expect(popperShown()).toBe(false);
  });

  it("wraps a long label onto more lines, beside its tag, and keeps the fields in the order the loader gives them", async () => {
    const long = "Number of participants with samples";
    const number = { ...col("people", long, "NON_NEGATIVE_INT"), binned: true };
    const { wrapper } = await mountOpen(async () => [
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
    const { wrapper, loader } = await mountOpen();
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
    const { wrapper } = await mountOpen();
    await settle();
    const status = rowOf(wrapper, "Status");
    const description = wrapper.find(
      `#${CSS.escape(status.attributes("aria-describedby")!.split(" ")[0]!)}`
    );
    expect(description.text()).toBe("Where the study stands");
    expect(status.text()).toContain("ontology");
    expect(rowOf(wrapper, "Withdrawn").text()).toContain("bool");
    expect(rowOf(wrapper, "Events").text()).toContain("ref_array");
  });

  it("moves with the arrow keys and opens a branch with the right arrow", async () => {
    const { wrapper } = await mountOpen();
    await settle();
    expect(rowOf(wrapper, "Collections").attributes("tabindex")).toBe("0");
    expect(rowOf(wrapper, "Status").attributes("tabindex")).toBe("-1");
    await press(rowOf(wrapper, "Collections").element, "ArrowDown");
    expect(document.activeElement).toBe(rowOf(wrapper, "Status").element);
    expect(rowOf(wrapper, "Status").attributes("tabindex")).toBe("0");

    await press(rowOf(wrapper, "Subpopulations").element, "ArrowRight");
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
    const { wrapper } = await mountOpen();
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
    const { wrapper, loader } = await mountOpen();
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
    const { wrapper } = await mountOpen();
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
    const { wrapper } = await mountOpen(async (trail) => {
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

  it("adds a chart from Enter on a column, a count tile from Enter on a table, and closes the dialogue", async () => {
    const { wrapper, host } = await mountOpen();
    await settle();
    await press(rowOf(wrapper, "Status").element, "Enter");
    await press(rowOf(wrapper, "Subpopulations").element, "Enter");
    const added = host.emitted("add")!.map(([entry]) => entry as IFieldNode);
    expect(added.map((entry) => [entry.kind, entry.dimension.value])).toEqual([
      ["column", "status"],
      ["table", "subpopulations"],
    ]);
    expect(rowOf(wrapper, "Subpopulations").attributes("aria-expanded")).toBe(
      "false"
    );
    expect(document.querySelector("[role=menu]")).toBeNull();
  });

  it("opens a table with the right arrow, and names the key of each row in its description", async () => {
    const { wrapper } = await mountOpen();
    await settle();
    const describe = (label: string) => {
      const row = rowOf(wrapper, label);
      return row
        .attributes("aria-describedby")!
        .split(" ")
        .map((id) => wrapper.find(`#${CSS.escape(id)}`).text());
    };
    expect(describe("Withdrawn")).toEqual(["Press Enter to add a chart."]);
    expect(describe("Status")).toEqual([
      "Where the study stands",
      "Press Enter to add a chart.",
    ]);
    expect(describe("Subpopulations")).toEqual([
      "Press Enter to add a count tile. Press the right arrow to open it.",
    ]);
    await press(rowOf(wrapper, "Subpopulations").element, "ArrowRight");
    expect(rowOf(wrapper, "Subpopulations").attributes("aria-expanded")).toBe(
      "true"
    );
  });

  it("opens the field list from an Add to dashboard button, in the same modal side dialogue as the filter picker", async () => {
    const { host } = mountSidebar();
    const button = host.get("[data-fields-open]");
    expect(button.text()).toContain("Add to dashboard");
    expect(document.querySelector('[role="tree"]')).toBeNull();
    await openDialog(host);
    expect(document.querySelector('[role="tree"]')).not.toBeNull();
    expect(
      document.querySelector("section[aria-label='Add to dashboard'] h2")
        ?.textContent
    ).toContain("Add to dashboard");
    expect(popperShown()).toBe(true);
    expect(document.body.classList.contains("no-scroll")).toBe(true);
  });

  it("keeps the search text, the opened branches and the loaded levels when the dialogue opens again", async () => {
    const { wrapper, host, loader } = await mountOpen();
    await settle();
    await rowOf(wrapper, "Subpopulations").trigger("click");
    await settle();
    await wrapper.find('input[type="search"]').setValue("countr");
    await settle();
    const before = labels(wrapper);
    const asked = loader.mock.calls.length;
    await rowOf(wrapper, "Subpopulations").trigger("dragstart");
    await afterFrame();
    expect(popperShown()).toBe(false);

    await openDialog(host);
    const again = new DOMWrapper(document.body);
    expect(popperShown()).toBe(true);
    expect(
      (again.get('input[type="search"]').element as HTMLInputElement).value
    ).toBe("countr");
    expect(labels(again)).toEqual(before);
    expect(rowOf(again, "Subpopulations").attributes("aria-expanded")).toBe(
      "true"
    );
    expect(loader.mock.calls).toHaveLength(asked);
  });

  it("keeps the fields a search hid shown, and the scroll position, when the dialogue opens again", async () => {
    const { wrapper, host } = await mountOpen();
    await settle();
    await wrapper.find('input[type="search"]').setValue("countr");
    await settle();
    await wrapper.findAll("[data-hidden-line] button")[0]!.trigger("click");
    const shown = labels(wrapper);
    const frame = wrapper.get("[data-fields-frame]").element;
    frame.scrollTop = 30;
    frame.dispatchEvent(new Event("scroll"));
    await rowOf(wrapper, "Subpopulations").trigger("dragstart");
    await afterFrame();

    await openDialog(host);
    const again = new DOMWrapper(document.body);
    expect(labels(again)).toEqual(shown);
    expect(again.get("[data-fields-frame]").element.scrollTop).toBe(
      frame.scrollTop
    );
  });

  it("closes the dialogue when a drag starts, after the drag has begun, and keeps it closed", async () => {
    const { wrapper, host } = await mountOpen();
    await settle();
    const row = rowOf(wrapper, "Subpopulations");
    await row.trigger("dragstart");
    expect(popperShown()).toBe(true);
    await afterFrame();
    expect(popperShown()).toBe(false);
    expect(host.emitted("dragStart")).toHaveLength(1);
    await row.trigger("dragend");
    await settle();
    expect(popperShown()).toBe(false);
  });

  it("hides the native drag image, since the page draws its own chip, and only the rows are draggable", async () => {
    const { wrapper } = await mountOpen();
    await settle();
    const setDragImage = vi.fn();
    await rowOf(wrapper, "Subpopulations").trigger("dragstart", {
      dataTransfer: {
        setData: vi.fn(),
        setDragImage,
        effectAllowed: "none",
      },
    });
    expect(setDragImage).toHaveBeenCalledTimes(1);
    const [chip] = setDragImage.mock.calls[0]!;
    expect((chip as HTMLElement).textContent).toBe("");
    expect(document.body.contains(chip as HTMLElement)).toBe(true);
    const draggable = [...document.querySelectorAll("[draggable=true]")];
    expect(draggable.length).toBeGreaterThan(0);
    expect(
      draggable.every((el) => el.getAttribute("role") === "treeitem")
    ).toBe(true);
    await afterFrame();
    expect(document.body.contains(chip as HTMLElement)).toBe(false);
  });

  it("closes the dialogue after Add, so the new panel is in view", async () => {
    const { wrapper, host } = await mountOpen();
    await settle();
    await press(rowOf(wrapper, "Status").element, "Enter");
    (document.activeElement as HTMLElement).click();
    await settle();
    expect(host.emitted("add")).toHaveLength(1);
    await afterFrame();
    expect(popperShown()).toBe(false);
  });

  it("emits the node on dragstart and a dragEnd at the end", async () => {
    const { wrapper, host } = await mountOpen();
    await settle();
    const row = rowOf(wrapper, "Subpopulations");
    expect(row.attributes("draggable")).toBe("true");
    await row.trigger("dragstart");
    await row.trigger("dragend");
    const [[started]] = host.emitted("dragStart")! as [[IFieldNode]];
    expect(started.kind).toBe("table");
    expect(started.dimension.value).toBe("subpopulations");
    expect(host.emitted("dragEnd")).toHaveLength(1);
  });

  it("says when a level fails to load and loads it again on Try again", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    let calls = 0;
    const { wrapper } = await mountOpen(async (trail) => {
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

  it("opens from a small primary button, unlike the outline filter picker", () => {
    const { host } = mountSidebar();
    const classes = host.get("[data-fields-open]").classes();
    expect(classes).toContain("bg-button-primary");
    expect(classes).not.toContain("bg-button-outline");
    expect(classes).toContain("h-button-small");
  });
});
