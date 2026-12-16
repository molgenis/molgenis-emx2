import { mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { nextTick } from "vue";
import type {
  ColumnType,
  IColumn,
  IRow,
} from "../../../../../metadata-utils/src/types";
import DisplayRecord from "../../../../app/components/display/Record.vue";

function column(id: string, columnType: ColumnType, label?: string): IColumn {
  return { id, label: label ?? id, columnType };
}

const twoSections: IColumn[] = [
  column("about", "SECTION", "About"),
  column("name", "STRING", "Name"),
  column("size", "HEADING", "Size"),
  column("weight", "DECIMAL", "Weight"),
  column("care", "SECTION", "Care"),
  column("diet", "STRING", "Diet"),
];

const twoSectionsRow: IRow = { name: "spike", weight: 15.7, diet: "insects" };

class FakeIntersectionObserver {
  static instances: FakeIntersectionObserver[] = [];
  disconnected = false;
  targets: Element[] = [];
  constructor(
    public callback: (entries: { isIntersecting: boolean }[]) => void,
    public options?: IntersectionObserverInit
  ) {
    FakeIntersectionObserver.instances.push(this);
  }
  observe(target: Element) {
    this.targets.push(target);
  }
  unobserve() {}
  disconnect() {
    this.disconnected = true;
  }
  takeRecords() {
    return [];
  }
}

function observerFor(boxId: string, within?: Element) {
  const observer = FakeIntersectionObserver.instances.find((instance) =>
    instance.targets.some(
      (target) => target.id === boxId && (!within || within.contains(target))
    )
  );
  if (!observer) {
    throw new Error(`no observer watches box ${boxId}`);
  }
  return observer;
}

function reportBox(boxId: string, isIntersecting: boolean) {
  observerFor(boxId).callback([{ isIntersecting }]);
}

function legendCurrent(wrapper: ReturnType<typeof mount>) {
  return wrapper
    .find("nav")
    .findAll("a")
    .map((link) => link.attributes("aria-current"));
}

function legendLabels(wrapper: ReturnType<typeof mount>) {
  const nav = wrapper.find("nav");
  return nav.exists() ? nav.findAll("a").map((link) => link.text()) : [];
}

describe("DisplayRecord", () => {
  let wrapper: ReturnType<typeof mount>;

  beforeEach(async () => {
    FakeIntersectionObserver.instances = [];
    vi.stubGlobal("IntersectionObserver", FakeIntersectionObserver);
    wrapper = mount(DisplayRecord, {
      props: { columns: twoSections, row: twoSectionsRow },
    });
    await nextTick();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  test("renders a section and each of its headings as sibling boxes, in reading order", () => {
    expect(
      wrapper.findAll("section").map((section) => section.attributes("id"))
    ).toEqual(["about", "size", "care"]);
    expect(wrapper.get("#about").find("#size").exists()).toBe(false);
  });

  test("titles a heading box one level below a section box", () => {
    expect(wrapper.get("#about").get("h2").text()).toBe("About");
    expect(wrapper.get("#about").find("h3").exists()).toBe(false);
    expect(wrapper.get("#size").get("h3").text()).toBe("Size");
    expect(wrapper.get("#size").find("h2").exists()).toBe(false);
  });

  test("renders no box for a top section holding nothing but headings, and aims its legend entry at the first box it does render", () => {
    const headingsOnly = mount(DisplayRecord, {
      props: {
        columns: [
          column("mg_top_of_form", "SECTION", "_top"),
          column("details", "HEADING", "Details"),
          column("name", "STRING", "Name"),
          column("care", "SECTION", "Care"),
          column("diet", "STRING", "Diet"),
        ],
        row: { name: "spike", diet: "insects" },
      },
    });

    expect(
      headingsOnly.findAll("section").map((section) => section.attributes("id"))
    ).toEqual(["details", "care"]);
    expect(legendLabels(headingsOnly)).toEqual(["Details", "Care"]);
  });

  test("renders no box for a named section holding nothing but headings, and keeps its legend entry", () => {
    const headingsOnly = mount(DisplayRecord, {
      props: {
        columns: [
          column("about", "SECTION", "About"),
          column("size", "HEADING", "Size"),
          column("weight", "DECIMAL", "Weight"),
          column("care", "SECTION", "Care"),
          column("diet", "STRING", "Diet"),
        ],
        row: { weight: 15.7, diet: "insects" },
      },
    });

    expect(
      headingsOnly.findAll("section").map((section) => section.attributes("id"))
    ).toEqual(["size", "care"]);
    expect(legendLabels(headingsOnly)).toEqual(["About", "Size", "Care"]);
  });

  test("marks the entry of the box now at the top, only that entry, and keeps it when another leaves the band", async () => {
    reportBox("size", true);
    await wrapper.vm.$nextTick();
    expect(legendCurrent(wrapper)).toEqual(["false", "true", "false"]);

    reportBox("care", true);
    await wrapper.vm.$nextTick();
    expect(legendCurrent(wrapper)).toEqual(["false", "false", "true"]);

    reportBox("size", false);
    await wrapper.vm.$nextTick();
    expect(legendCurrent(wrapper)).toEqual(["false", "false", "true"]);
  });

  test("marks the first legend entry active from the start, in both legend shapes, until a real box reports in view", async () => {
    expect(legendCurrent(wrapper)).toEqual(["true", "false", "false"]);

    reportBox("care", true);
    await wrapper.vm.$nextTick();
    expect(legendCurrent(wrapper)).toEqual(["false", "false", "true"]);

    const oneSection = mount(DisplayRecord, {
      props: {
        columns: [
          column("mg_top_of_form", "SECTION", "_top"),
          column("name", "STRING", "Name"),
          column("details", "HEADING", "Details"),
          column("status", "STRING", "Status"),
          column("heading2", "HEADING", "Heading2"),
          column("weight", "DECIMAL", "Weight"),
        ],
        row: { name: "spike", status: "available", weight: 15.7 },
      },
    });
    await nextTick();
    expect(legendCurrent(oneSection)).toEqual(["true", "false"]);
  });

  test("treats a report naming a box the row's data just dropped as no report, lighting up the first surviving entry", async () => {
    reportBox("care", true);
    await nextTick();
    expect(legendCurrent(wrapper)).toEqual(["false", "false", "true"]);

    await wrapper.setProps({
      row: { name: "spike", weight: 15.7, diet: "" },
    });
    await nextTick();

    expect(legendLabels(wrapper)).toEqual(["About", "Size"]);
    expect(legendCurrent(wrapper)).toEqual(["true", "false"]);
  });

  test("stops watching its boxes when the record leaves the page", () => {
    expect(
      FakeIntersectionObserver.instances.map((o) => o.disconnected)
    ).toEqual([false, false, false]);

    wrapper.unmount();

    expect(
      FakeIntersectionObserver.instances.map((o) => o.disconnected)
    ).toEqual([true, true, true]);
  });

  test("watches a band across the top of the viewport, which a box taller than it can still cross", () => {
    expect(
      FakeIntersectionObserver.instances.map((instance) =>
        instance.targets.map((target) => target.id)
      )
    ).toEqual([["about"], ["size"], ["care"]]);

    expect(
      FakeIntersectionObserver.instances.map((instance) => instance.options)
    ).toEqual([
      { root: null, rootMargin: "0px 0px -80% 0px", threshold: 0 },
      { root: null, rootMargin: "0px 0px -80% 0px", threshold: 0 },
      { root: null, rootMargin: "0px 0px -80% 0px", threshold: 0 },
    ]);
  });

  test("watches nothing at all when the legend is off", async () => {
    FakeIntersectionObserver.instances = [];

    const noLegend = mount(DisplayRecord, {
      props: {
        columns: twoSections,
        row: twoSectionsRow,
        showTableOfContents: false,
      },
    });
    await nextTick();

    expect(FakeIntersectionObserver.instances).toEqual([]);
    expect(noLegend.find("nav").exists()).toBe(false);
  });

  test("starts watching a box whose tracking turns on after mount", async () => {
    FakeIntersectionObserver.instances = [];

    const latecomer = mount(DisplayRecord, {
      props: {
        columns: twoSections,
        row: twoSectionsRow,
        showTableOfContents: false,
      },
    });
    await nextTick();
    expect(FakeIntersectionObserver.instances).toEqual([]);

    await latecomer.setProps({ showTableOfContents: true });
    await nextTick();

    expect(
      FakeIntersectionObserver.instances.flatMap((instance) =>
        instance.targets.map((target) => target.id)
      )
    ).toContain("about");
  });

  test("renders each field value", () => {
    const text = wrapper.get("#about").text();
    expect(text).toContain("spike");
    expect(wrapper.get("#care").text()).toContain("insects");
  });

  test("lists one legend entry per rendered section", () => {
    expect(legendLabels(wrapper)).toEqual(["About", "Size", "Care"]);
  });

  test("nests a heading entry inside its own section's entry", () => {
    const topLevel = wrapper.get("nav").findAll(":scope > ul > li");

    expect(topLevel.map((entry) => entry.get("a").text())).toEqual([
      "About",
      "Care",
    ]);
    expect(topLevel[0]!.findAll("ul a").map((link) => link.text())).toEqual([
      "Size",
    ]);
    expect(topLevel[1]!.findAll("ul a")).toEqual([]);
  });

  test("scrolls a section into view when its legend entry is clicked", async () => {
    const attached = mount(DisplayRecord, {
      props: { columns: twoSections, row: twoSectionsRow },
      attachTo: document.body,
    });
    await nextTick();

    const scrollIntoView = vi.fn();
    const sizeSection = document.getElementById("size")!;
    sizeSection.scrollIntoView = scrollIntoView;

    await attached.get("nav").findAll("a")[1]!.trigger("click");

    expect(scrollIntoView).toHaveBeenCalledOnce();
    expect(scrollIntoView.mock.instances[0]).toBe(sizeSection);

    attached.unmount();
  });

  test("marks a section active on click, even when it never crosses the band", async () => {
    const attached = mount(DisplayRecord, {
      props: { columns: twoSections, row: twoSectionsRow },
      attachTo: document.body,
    });
    await nextTick();
    expect(legendCurrent(attached)).toEqual(["true", "false", "false"]);

    await attached.get("nav").findAll("a")[2]!.trigger("click");
    await nextTick();

    expect(legendCurrent(attached)).toEqual(["false", "false", "true"]);
    attached.unmount();
  });

  test("scrolls a headings-only section's entry to the first heading it did render", async () => {
    const attached = mount(DisplayRecord, {
      props: {
        columns: [
          column("mg_top_of_form", "SECTION", "_top"),
          column("details", "HEADING", "Details"),
          column("name", "STRING", "Name"),
          column("care", "SECTION", "Care"),
          column("diet", "STRING", "Diet"),
        ],
        row: { name: "spike", diet: "insects" },
      },
      attachTo: document.body,
    });
    await nextTick();

    expect(document.getElementById("mg_top_of_form")).toBeNull();

    const scrollIntoView = vi.fn();
    const detailsSection = document.getElementById("details")!;
    detailsSection.scrollIntoView = scrollIntoView;

    await attached.get("nav").findAll("a")[0]!.trigger("click");

    expect(scrollIntoView).toHaveBeenCalledOnce();
    expect(scrollIntoView.mock.instances[0]).toBe(detailsSection);

    attached.unmount();
  });

  test("gives the unnamed top section no legend entry, and leaves the section itself unheaded", () => {
    const topped = mount(DisplayRecord, {
      props: {
        columns: [
          column("mg_top_of_form", "SECTION", "_top"),
          column("name", "STRING", "Name"),
          column("care", "SECTION", "Care"),
          column("diet", "STRING", "Diet"),
        ],
        row: { name: "spike", diet: "insects" },
      },
    });

    expect(legendLabels(topped)).toEqual(["Care"]);
    expect(topped.get("#mg_top_of_form").find("h2").exists()).toBe(false);
  });

  test("lists the boxes of a lone section as siblings, because nesting them all under it says nothing", () => {
    const oneSection = mount(DisplayRecord, {
      props: {
        columns: [
          column("mg_top_of_form", "SECTION", "_top"),
          column("name", "STRING", "Name"),
          column("details", "HEADING", "Details"),
          column("status", "STRING", "Status"),
          column("heading2", "HEADING", "Heading2"),
          column("weight", "DECIMAL", "Weight"),
        ],
        row: { name: "spike", status: "available", weight: 15.7 },
      },
    });

    expect(legendLabels(oneSection)).toEqual(["Details", "Heading2"]);
    const topLevel = oneSection.get("nav").findAll(":scope > ul > li");
    expect(topLevel.map((entry) => entry.get("a").text())).toEqual([
      "Details",
      "Heading2",
    ]);
    expect(oneSection.get("nav").findAll("ul ul")).toEqual([]);
  });

  test("titles the legend with every key value of the record, joined", () => {
    const withKeys = (row: IRow) =>
      mount(DisplayRecord, {
        props: {
          columns: [
            { ...column("name", "STRING", "Name"), key: 1 },
            {
              ...column("category", "REF", "Category"),
              key: 1,
              refSchemaId: "pet store",
              refTableId: "Category",
              refLabel: "${name}",
              refLabelDefault: "${name}",
            },
            column("status", "STRING", "Status"),
            column("details", "HEADING", "Details"),
            column("weight", "DECIMAL", "Weight"),
          ],
          row,
        },
      });

    expect(
      withKeys({
        name: "spike",
        category: { name: "dog" },
        status: "available",
        weight: 15.7,
      })
        .get("nav")
        .get("h2")
        .text()
    ).toBe("spike - dog");
    expect(
      withKeys({ name: "spike", status: "available", weight: 15.7 })
        .get("nav")
        .get("h2")
        .text()
    ).toBe("spike");
  });

  test("titles the legend with the titleTemplate prop", () => {
    const columns: IColumn[] = [
      { ...column("name", "STRING", "Name"), key: 1 },
      column("status", "STRING", "Status"),
      column("details", "HEADING", "Details"),
      column("weight", "DECIMAL", "Weight"),
    ];
    const row = { name: "spike", status: "available", weight: 15.7 };

    expect(
      mount(DisplayRecord, {
        props: { columns, row, titleTemplate: "${name}, a good dog" },
      })
        .get("nav")
        .get("h2")
        .text()
    ).toBe("spike, a good dog");
  });

  test("titles the legend with the TITLE column over the titleTemplate, at any length, and with the template when the TITLE is empty", () => {
    const columns: IColumn[] = [
      { ...column("name", "STRING", "Name"), key: 1 },
      { ...column("fullName", "STRING", "Full name"), display: "TITLE" },
      column("details", "HEADING", "Details"),
      column("weight", "DECIMAL", "Weight"),
    ];
    const legendTitle = (row: IRow) =>
      mount(DisplayRecord, {
        props: { columns, row, titleTemplate: "${name}" },
      })
        .get("nav")
        .get("h2")
        .text();

    expect(
      legendTitle({
        name: "spike",
        fullName: "Spike the very good dog",
        weight: 15.7,
      })
    ).toBe("Spike the very good dog");
    expect(legendTitle({ name: "spike", fullName: null, weight: 15.7 })).toBe(
      "spike"
    );
  });

  describe("falls back to the key values when the titleTemplate cannot give a short title", () => {
    const columns: IColumn[] = [
      { ...column("name", "STRING", "Name"), key: 1 },
      column("status", "STRING", "Status"),
      column("details", "HEADING", "Details"),
      column("weight", "DECIMAL", "Weight"),
    ];
    const row = { name: "spike", status: "available", weight: 15.7 };
    const legendTitle = (titleTemplate: string) =>
      mount(DisplayRecord, { props: { columns, row, titleTemplate } })
        .get("nav")
        .get("h2")
        .text();

    test("keeps a template title of 19 characters", () => {
      expect(legendTitle("${name}, a good dog!!")).toBe("spike, a good dog!!");
    });

    test("uses the key values once the template title reaches 20 characters", () => {
      expect(legendTitle("${name}, a good dog!!!")).toBe("spike");
    });

    test("uses the key values when the template renders to nothing", () => {
      expect(legendTitle("${status_missing}")).toBe("spike");
    });
  });

  test("never shortens a long key title when there is no titleTemplate", () => {
    const longKey = "bbmri-eric:ID:DE_biobank1:collection:coll1";
    expect(
      mount(DisplayRecord, {
        props: {
          columns: [
            { ...column("name", "STRING", "Name"), key: 1 },
            column("details", "HEADING", "Details"),
            column("weight", "DECIMAL", "Weight"),
          ],
          row: { name: longKey, weight: 15.7 },
        },
      })
        .get("nav")
        .get("h2")
        .text()
    ).toBe(longKey);
  });

  test("wraps a legend title that has no spaces, so a long key stays inside the legend", () => {
    const row = { name: "bbmri-eric:ID:DE_biobank1:collection:coll1" };

    expect(
      mount(DisplayRecord, {
        props: {
          columns: [
            { ...column("name", "STRING", "Name"), key: 1 },
            column("details", "HEADING", "Details"),
            column("weight", "DECIMAL", "Weight"),
          ],
          row: { ...row, weight: 15.7 },
        },
      })
        .get("nav")
        .get("h2")
        .classes()
    ).toContain("break-words");
  });

  test("reveals the legend at the same width the layout gives it a column, so it never stacks", () => {
    const revealAt = wrapper
      .get("nav")
      .classes()
      .find((name) => name.endsWith(":block"));
    const columnsAt = wrapper
      .get("aside")
      .classes()
      .find((name) => name.endsWith(":sticky"));

    expect(wrapper.get("nav").classes()).toContain("hidden");
    expect(revealAt?.split(":")[0]).toBe(columnsAt?.split(":")[0]);
    expect(revealAt).toBe("lg:block");
    expect(columnsAt).toBe("lg:sticky");
  });

  test("renders no legend below two boxes", () => {
    const single = mount(DisplayRecord, {
      props: {
        columns: [
          column("about", "SECTION", "About"),
          column("name", "STRING", "Name"),
        ],
        row: { name: "spike" },
      },
    });

    expect(single.find("nav").exists()).toBe(false);
    expect(single.get("#about").text()).toContain("spike");
    expect(single.get("#about").find("dl").exists()).toBe(false);
  });

  test("renders each box as a plain heading and list, with no card and no lg:gap-2.5, when the layout is PLAIN", () => {
    const noCards = mount(DisplayRecord, {
      props: {
        columns: twoSections,
        row: twoSectionsRow,
        layout: "PLAIN",
      },
    });

    expect(noCards.findAll("section")).toHaveLength(0);
    expect(noCards.get("#about").get("h2").text()).toBe("About");
    expect(noCards.get("#about").text()).toContain("spike");
    expect(noCards.get("main").get("div.grid").classes()).not.toContain(
      "lg:gap-2.5"
    );
  });

  test("puts the value slot's content in place of one field's value, and the other fields still render their own values", () => {
    const withSlot = mount(DisplayRecord, {
      props: { columns: twoSections, row: twoSectionsRow },
      slots: {
        value: `<template #value="{ field }"><b v-if="field.id === 'name'">slotted {{ field.value }}</b></template>`,
      },
    });

    expect(withSlot.get("#about b").text()).toBe("slotted spike");
    expect(withSlot.get("#size").text()).toContain("15.7");
    expect(withSlot.get("#care").text()).toContain("insects");
    expect(withSlot.findAll("b")).toHaveLength(1);
  });

  test("renders the header slot's content in the record header", () => {
    const withHeader = mount(DisplayRecord, {
      props: { columns: twoSections, row: twoSectionsRow },
      slots: { header: "<span>Home / Pets</span>" },
    });

    expect(withHeader.get("header").text()).toBe("Home / Pets");
  });

  test("renders the intro slot's content above the first section", () => {
    const withIntro = mount(DisplayRecord, {
      props: { columns: twoSections, row: twoSectionsRow },
      slots: { intro: '<p id="intro">Welcome</p>' },
    });

    const main = withIntro.get("main");
    const intro = main.get("#intro").element;
    const firstSection = main.get("#about").element;
    expect(
      intro.compareDocumentPosition(firstSection) &
        Node.DOCUMENT_POSITION_FOLLOWING
    ).toBeTruthy();
  });

  test("renders the value of a section's only field without a label", () => {
    const single = mount(DisplayRecord, {
      props: {
        columns: [
          column("about", "SECTION", "About"),
          column("name", "STRING", "Name"),
        ],
        row: { name: "spike" },
      },
    });

    expect(single.get("#about").text()).toContain("spike");
    expect(single.find("dt").exists()).toBe(false);
    expect(single.get("#about").text()).not.toContain("Name");
  });

  test("keeps the labels when a section has two fields", () => {
    const two = mount(DisplayRecord, {
      props: {
        columns: [
          column("about", "SECTION", "About"),
          column("name", "STRING", "Name"),
          column("diet", "STRING", "Diet"),
        ],
        row: { name: "spike", diet: "insects" },
      },
    });

    expect(two.findAll("dt").map((term) => term.text())).toEqual([
      "Name",
      "Diet",
    ]);
  });

  test("renders no header element when the caller gives no header slot", () => {
    expect(wrapper.find("header").exists()).toBe(false);
  });
});
