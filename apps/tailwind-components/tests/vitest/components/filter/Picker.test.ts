import { describe, it, expect, vi, beforeEach } from "vitest";
import { flushPromises, mount } from "@vue/test-utils";
import { nextTick } from "vue";
import Picker from "../../../../app/components/filter/Picker.vue";
import type { IColumn } from "../../../../../metadata-utils/src/types";

const metadata = vi.hoisted(() => ({
  tables: {} as Record<string, unknown[]>,
}));

vi.mock("../../../../app/composables/fetchTableMetadata", () => ({
  default: async (_schema: string, table: string) => ({
    columns: metadata.tables[table] ?? [],
  }),
}));

vi.mock("../../../../app/components/BaseIcon.vue", () => ({
  default: {
    name: "BaseIcon",
    props: ["name", "width"],
    template: '<span :data-icon="name"></span>',
  },
}));

const ontologyCol: IColumn = {
  id: "status",
  label: "Status",
  columnType: "ONTOLOGY",
  table: "MyTable",
  position: 0,
} as IColumn;

const stringCol: IColumn = {
  id: "notes",
  label: "Notes",
  columnType: "STRING",
  table: "MyTable",
  position: 1,
} as IColumn;

const boolCol: IColumn = {
  id: "active",
  label: "Active",
  columnType: "BOOL",
  table: "MyTable",
  position: 2,
} as IColumn;

const refCol: IColumn = {
  id: "category",
  label: "Category",
  columnType: "REF",
  table: "MyTable",
  refTableId: "Category",
  position: 3,
} as IColumn;

const selectCol: IColumn = {
  id: "contactPoint",
  label: "Contact Point",
  columnType: "SELECT",
  table: "MyTable",
  refTableId: "Persons",
  position: 4,
} as IColumn;

const multiselectCol: IColumn = {
  id: "tags",
  label: "Tags",
  columnType: "MULTISELECT",
  table: "MyTable",
  refTableId: "Tag",
  position: 5,
} as IColumn;

const headingCol: IColumn = {
  id: "section1",
  label: "Section",
  columnType: "HEADING",
  table: "MyTable",
  position: 6,
} as IColumn;

const mgCol: IColumn = {
  id: "mg_insertedOn",
  label: "Inserted on",
  columnType: "DATETIME",
  table: "MyTable",
  position: 7,
} as IColumn;

const allColumns: IColumn[] = [
  ontologyCol,
  stringCol,
  boolCol,
  refCol,
  selectCol,
  multiselectCol,
  headingCol,
  mgCol,
];

function mountPicker(
  overrides: {
    modelValue?: boolean;
    columns?: IColumn[];
    visibleFilterIds?: Set<string>;
  } = {}
) {
  return mount(Picker, {
    props: {
      modelValue: overrides.modelValue ?? true,
      columns: overrides.columns ?? allColumns,
      visibleFilterIds: overrides.visibleFilterIds ?? new Set(["status"]),
      schemaId: "pet-store",
      tableId: "MyTable",
    },
    attachTo: document.body,
  });
}

const rows = () =>
  Array.from(
    document.body.querySelectorAll<HTMLElement>(
      '[role="treeitem"][aria-checked]'
    )
  );
const rowOf = (label: string) =>
  rows().find((row) => row.textContent?.includes(label));
const isChecked = (label: string) =>
  rowOf(label)?.getAttribute("aria-checked") === "true";
const buttonOf = (text: string) =>
  Array.from(document.body.querySelectorAll("button")).find((b) =>
    b.textContent?.trim().includes(text)
  );

describe("Picker", () => {
  beforeEach(() => {
    document.body.innerHTML = "";
  });

  async function open(
    overrides: Parameters<typeof mountPicker>[0] = {}
  ): Promise<ReturnType<typeof mountPicker>> {
    const wrapper = mountPicker(overrides);
    await new Promise((done) => setTimeout(done, 150));
    await flushPromises();
    return wrapper;
  }

  it("renders modal when modelValue is true", async () => {
    const wrapper = await open({ modelValue: true });
    expect(document.body.innerHTML).toContain("Customize filters");
    wrapper.unmount();
  });

  it("does not render modal content when modelValue is false", async () => {
    const wrapper = await open({ modelValue: false });
    expect(document.body.innerHTML).not.toContain("Customize filters");
    wrapper.unmount();
  });

  it("shows every column except headings and mg_ ones, each with a checkbox and its lower-case type", async () => {
    const wrapper = await open();
    expect(
      rows().map((row) => row.querySelector("[id*='-label-']")?.textContent)
    ).toEqual([
      "Status",
      "Notes",
      "Active",
      "Category",
      "Contact Point",
      "Tags",
    ]);
    expect(rowOf("Status")?.textContent).toContain("ontology");
    expect(rowOf("Notes")?.textContent).toContain("string");
    expect(document.body.innerHTML).not.toContain("Section");
    expect(document.body.innerHTML).not.toContain("Inserted on");
    wrapper.unmount();
  });

  it("finds a column by search", async () => {
    const wrapper = await open();
    const searchInput = document.body.querySelector(
      'input[type="search"]'
    ) as HTMLInputElement;
    searchInput.value = "notes";
    searchInput.dispatchEvent(new Event("input", { bubbles: true }));
    await flushPromises();
    expect(rows().map((row) => row.textContent)).toEqual([
      expect.stringContaining("Notes"),
    ]);
    wrapper.unmount();
  });

  it("checks the filters in visibleFilterIds on open and no others", async () => {
    const wrapper = await open({ visibleFilterIds: new Set(["status"]) });
    expect(isChecked("Status")).toBe(true);
    expect(isChecked("Active")).toBe(false);
    wrapper.unmount();
  });

  it("toggles the local selection on a row click without emitting apply or touching the parent set", async () => {
    const initialIds = new Set(["status"]);
    const wrapper = await open({ visibleFilterIds: initialIds });
    rowOf("Active")!.click();
    await flushPromises();
    expect(isChecked("Active")).toBe(true);
    expect(wrapper.emitted("apply")).toBeFalsy();
    expect(initialIds.has("active")).toBe(false);
    wrapper.unmount();
  });

  it("emits apply with selected IDs when Apply is clicked", async () => {
    const wrapper = await open({ visibleFilterIds: new Set(["status"]) });
    buttonOf("Apply")?.click();
    await flushPromises();
    const emittedSet = wrapper.emitted("apply")![0]![0] as Set<string>;
    expect(emittedSet instanceof Set).toBe(true);
    expect(emittedSet.has("status")).toBe(true);
    expect(wrapper.emitted("update:modelValue")![0]![0]).toBe(false);
    wrapper.unmount();
  });

  it("emits cancel and closes when Cancel is clicked", async () => {
    const wrapper = await open({ visibleFilterIds: new Set(["status"]) });
    buttonOf("Cancel")?.click();
    await flushPromises();
    expect(wrapper.emitted("cancel")).toBeTruthy();
    expect(wrapper.emitted("update:modelValue")![0]![0]).toBe(false);
    wrapper.unmount();
  });

  it("reset restores default filter set without applying", async () => {
    const wrapper = await open({ visibleFilterIds: new Set(["active"]) });
    buttonOf("Reset")?.click();
    await flushPromises();
    expect(wrapper.emitted("apply")).toBeFalsy();
    expect(wrapper.emitted("reset")).toBeTruthy();
    wrapper.unmount();
  });

  it("REF, SELECT and MULTISELECT columns are checkable and openable", async () => {
    const wrapper = await open();
    for (const label of ["Category", "Contact Point", "Tags"]) {
      expect(rowOf(label)?.getAttribute("aria-checked")).toBe("false");
      expect(rowOf(label)?.getAttribute("aria-expanded")).toBe("false");
    }
    expect(rowOf("Status")?.hasAttribute("aria-expanded")).toBe(false);
    wrapper.unmount();
  });

  it("Clear button deselects all filters without applying", async () => {
    const wrapper = await open({
      visibleFilterIds: new Set(["status", "active"]),
    });
    buttonOf("Clear")?.click();
    await flushPromises();
    expect(wrapper.emitted("apply")).toBeFalsy();
    expect(
      rows().some((row) => row.getAttribute("aria-checked") === "true")
    ).toBe(false);
    wrapper.unmount();
  });

  it("Select all selects every selectable column including REF", async () => {
    const wrapper = await open({ visibleFilterIds: new Set() });
    buttonOf("Select all")?.click();
    await flushPromises();
    expect(wrapper.emitted("apply")).toBeFalsy();
    expect(rows().length).toBeGreaterThan(0);
    expect(
      rows().every((row) => row.getAttribute("aria-checked") === "true")
    ).toBe(true);
    expect(isChecked("Category")).toBe(true);
    wrapper.unmount();
  });

  it("a row click on a REF toggles its checkbox; the caret only opens it", async () => {
    const wrapper = await open({ visibleFilterIds: new Set() });
    rowOf("Category")!.click();
    await flushPromises();
    expect(isChecked("Category")).toBe(true);
    const caret = rowOf("Category")!.querySelector<HTMLElement>(
      "span[aria-hidden] [data-icon]"
    )!;
    caret.click();
    await flushPromises();
    expect(isChecked("Category")).toBe(true);
    expect(rowOf("Category")?.getAttribute("aria-expanded")).toBe("true");
    wrapper.unmount();
  });

  it("Clear then Apply emits apply with empty Set", async () => {
    const wrapper = await open({
      visibleFilterIds: new Set(["status", "active"]),
    });
    buttonOf("Clear")?.click();
    await flushPromises();
    buttonOf("Apply")?.click();
    await flushPromises();
    const emittedSet = wrapper.emitted("apply")![0]![0] as Set<string>;
    expect(emittedSet.size).toBe(0);
    wrapper.unmount();
  });

  it("applies a selection three levels deep, with dotted ids and the labels of every step", async () => {
    const link = (id: string, label: string, table: string, to: string) =>
      ({
        id,
        label,
        columnType: "REF",
        table,
        refTableId: to,
        refSchemaId: "pet-store",
        position: 0,
      } as IColumn);
    metadata.tables = {
      B: [link("c", "C link", "B", "C")],
      C: [link("d", "D link", "C", "D")],
      D: [
        {
          id: "code",
          label: "Code",
          columnType: "STRING",
          table: "D",
          position: 0,
        },
      ],
    };
    const wrapper = await open({
      columns: [link("b", "B link", "MyTable", "B")],
      visibleFilterIds: new Set(),
    });
    for (const label of ["B link", "C link", "D link"]) {
      const caret = rowOf(label)!.querySelector<HTMLElement>(
        "span[aria-hidden] [data-icon]"
      )!;
      caret.click();
      await flushPromises();
    }
    rowOf("Code")!.click();
    await flushPromises();
    buttonOf("Apply")?.click();
    await flushPromises();
    const [ids, meta] = wrapper.emitted("apply")![0] as [
      Set<string>,
      Map<string, { labelParts: string[]; columnType: string }>
    ];
    expect([...ids]).toEqual(["b.c.d.code"]);
    expect(meta.get("b.c.d.code")).toMatchObject({
      labelParts: ["B link", "C link", "D link", "Code"],
      columnType: "STRING",
    });
    wrapper.unmount();
  });
});
