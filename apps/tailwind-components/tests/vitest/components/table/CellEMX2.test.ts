import { flushPromises, mount } from "@vue/test-utils";
import { beforeEach, describe, expect, it } from "vitest";
import CellEMX2 from "../../../../app/components/table/CellEMX2.vue";
import ShowMore from "../../../../app/components/ShowMore.vue";
import ValueEMX2 from "../../../../app/components/value/EMX2.vue";
import type {
  columnValue,
  IColumn,
} from "../../../../../metadata-utils/src/types";

const arrayColumn: IColumn = {
  id: "tags",
  label: "Tags",
  columnType: "STRING_ARRAY",
};

const eight = Array.from({ length: 8 }, (_, index) => `Tag ${index + 1}`);

beforeEach(() => {
  (globalThis as any).ResizeObserver = class {
    observe() {}
    disconnect() {}
  };
});

describe("table/CellEMX2.vue", () => {
  it("routes its value through the same component the detail view uses", () => {
    const wrapper = mount(CellEMX2, {
      props: { metadata: arrayColumn, data: eight },
    });

    expect(wrapper.findComponent(ValueEMX2).exists()).toBe(true);
    expect(wrapper.text()).toContain("Tag 1");
    expect(wrapper.text()).toContain("Tag 8");
  });

  it("does not collapse the value, because the cell bounds it itself", () => {
    const wrapper = mount(CellEMX2, {
      props: { metadata: arrayColumn, data: eight },
    });

    expect(wrapper.findComponent(ValueEMX2).props("truncate")).toBe(false);
    expect(wrapper.findComponent(ShowMore).props("truncate")).toBe(false);
  });

  it("keeps far fewer values in the DOM than a record page does", () => {
    const many = Array.from({ length: 500 }, (_, i) => `Tag ${i + 1}`);
    const wrapper = mount(CellEMX2, {
      props: { metadata: arrayColumn, data: many },
    });

    expect(wrapper.text()).toContain("Tag 10");
    expect(wrapper.text()).not.toContain("Tag 11");
  });

  it("renders an ontology term as a link that opens it, as a ref does", async () => {
    const cases: [IColumn["columnType"], columnValue][] = [
      ["ONTOLOGY", { name: "herbivorous mammals" }],
      ["ONTOLOGY_ARRAY", [{ name: "herbivorous mammals" }]],
    ];
    for (const [columnType, data] of cases) {
      const metadata: IColumn = {
        id: "tags",
        label: "Tags",
        columnType,
        refSchemaId: "pet store",
        refTableId: "Tag",
      };
      const wrapper = mount(CellEMX2, { props: { metadata, data } });

      await wrapper.get("button").trigger("click");

      expect(wrapper.text()).toContain("herbivorous mammals");
      expect(wrapper.emitted("cellClicked")?.[0]?.[0]).toMatchObject({
        metadata: { id: "tags" },
      });
    }
  });

  it("renders an empty cell for a missing value", () => {
    const wrapper = mount(CellEMX2, {
      props: { metadata: arrayColumn, data: null },
    });

    expect(wrapper.findComponent(ValueEMX2).exists()).toBe(false);
    expect(wrapper.text().trim()).toBe("");
  });
});

describe("table/CellEMX2.vue with enum columns", () => {
  it.each([
    ["ENUM", "open", ["open"]],
    ["ENUM_ARRAY", ["research", "rare"], ["research", "rare"]],
  ] as const)("shows the value of an %s cell", (columnType, data, expected) => {
    const wrapper = mount(CellEMX2, {
      props: {
        metadata: { id: "col", label: "Col", columnType },
        data: data as columnValue,
      },
    });

    for (const text of expected) {
      expect(wrapper.text()).toContain(text);
    }
    expect(wrapper.text()).not.toContain("ENUM");
  });

  it("plain renders only its slot and attributes and measures nothing", async () => {
    let observed = 0;
    (globalThis as any).ResizeObserver = class {
      observe() {
        observed += 1;
      }
      disconnect() {}
    };
    const wrapper = mount(CellEMX2, {
      props: { plain: true },
      attrs: { role: "gridcell", "data-row": "3" },
      slots: { default: "<b>12</b>" },
    });
    await flushPromises();
    expect(wrapper.element.tagName).toBe("TD");
    expect(wrapper.attributes("role")).toBe("gridcell");
    expect(wrapper.attributes("data-row")).toBe("3");
    expect(wrapper.find("b").text()).toBe("12");
    expect(observed).toBe(0);
  });
});
