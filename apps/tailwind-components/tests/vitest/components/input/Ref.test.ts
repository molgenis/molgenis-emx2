import { enableAutoUnmount, flushPromises, mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { defineComponent, h, ref } from "vue";
import InputRef from "../../../../app/components/input/Ref.vue";
import InputRefRowDetailsModal from "../../../../app/components/input/ref/RowDetailsModal.vue";

const fetchTableData = vi.hoisted(() => vi.fn());
const refTable = vi.hoisted(() => ({
  metadata: {} as Record<string, unknown>,
}));

const refTablePermission = vi.hoisted(() => ({ canInsert: false }));

vi.mock("../../../../app/composables/useSession", () => ({
  useSession: async (schemaId: string) => ({
    session: ref({
      email: "user@test.com",
      admin: false,
      tablePermissions: {
        [schemaId]: [
          { id: "test-table", name: "test-table", ...refTablePermission },
        ],
      },
    }),
  }),
}));

vi.mock("../../../../app/components/form/EditModal.vue", () => ({
  default: defineComponent({
    props: ["schemaId", "metadata", "isInsert"],
    emits: ["update:addedFormValues"],
    setup(props, { emit }) {
      return () =>
        h(
          "button",
          {
            id: "save-added-row",
            "data-schema": props.schemaId,
            onClick: () => emit("update:addedFormValues", { id: "new" }),
          },
          "save"
        );
    },
  }),
}));

vi.mock("../../../../app/composables/fetchTableMetadata", () => {
  return {
    default: async () => refTable.metadata,
  };
});

vi.mock("../../../../app/composables/fetchTableData", () => {
  return { default: fetchTableData };
});

vi.mock("../../../../app/utils/getPrimaryKey", () => {
  return {
    getPrimaryKey: async (row: { id: string }) => ({ id: row.id }),
  };
});

const ALL_ROWS = Array.from({ length: 45 }, (_, i) => ({
  id: `r${i + 1}`,
  name: `Row ${i + 1}`,
}));
const label = (position: number) => `Row ${position}`;
const labels = (from: number, to: number) =>
  Array.from({ length: to - from + 1 }, (_, i) => label(from + i));

let tableRows = ALL_ROWS;

beforeEach(() => {
  tableRows = ALL_ROWS;
  refTable.metadata = { id: "MockId", label: "Mock label", columns: [] };
  refTablePermission.canInsert = false;
  fetchTableData.mockReset();
  fetchTableData.mockImplementation(async (_schema, _table, query) => {
    const keys = query?.filter?.equals;
    if (keys) {
      const wanted = [keys].flat().map((key: { id: string }) => key.id);
      const rows = tableRows.filter((row) => wanted.includes(row.id));
      return { rows, count: rows.length };
    }
    const term = (query?.searchTerms ?? "").toLowerCase();
    const matching = tableRows.filter((row) =>
      row.name.toLowerCase().includes(term)
    );
    const offset = query?.offset ?? 0;
    const limit = query?.limit ?? 20;
    return {
      rows: matching.slice(offset, offset + limit),
      count: matching.length,
    };
  });
});

enableAutoUnmount(afterEach);

afterEach(() => {
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});

async function mountRef(props: Record<string, unknown> = {}) {
  const wrapper = mount(InputRef, {
    attachTo: document.body,
    props: {
      id: "r",
      refSchemaId: "test-schema",
      refTableId: "test-table",
      refLabel: "${name}",
      isArray: false,
      limit: 20,
      ...props,
    },
  });
  await flushPromises();
  return wrapper;
}

type Wrapper = Awaited<ReturnType<typeof mountRef>>;

const toggle = (wrapper: Wrapper) => wrapper.find('button[role="combobox"]');
const optionTexts = (wrapper: Wrapper) =>
  wrapper.findAll('ul[role="listbox"] li[role="option"]').map((o) => o.text());
const chipTexts = (wrapper: Wrapper) =>
  wrapper.findAll('button[aria-label^="Remove "]').map((c) => c.text());
const pageQueries = () =>
  fetchTableData.mock.calls
    .map(([, , query]) => query)
    .filter((query) => !query?.filter);

function stubObserver() {
  let callback: IntersectionObserverCallback = () => {};
  class MockObserver {
    constructor(cb: IntersectionObserverCallback) {
      callback = cb;
    }
    observe = () => {};
    unobserve = () => {};
    disconnect = () => {};
  }
  vi.stubGlobal("IntersectionObserver", MockObserver);
  return async () => {
    callback(
      [{ isIntersecting: true } as IntersectionObserverEntry],
      {} as IntersectionObserver
    );
    await flushPromises();
  };
}

describe("Ref, select above the limit", () => {
  it.each([
    ["REF above limit", { isArray: false, limit: 20 }],
    ["REF_ARRAY above limit", { isArray: true, limit: 20 }],
    ["SELECT, limit 0", { isArray: false, limit: 0 }],
    ["MULTISELECT, limit 0", { isArray: true, limit: 0 }],
  ])("%s renders the listbox", async (_title, props) => {
    tableRows = props.limit === 0 ? ALL_ROWS.slice(0, 6) : ALL_ROWS;
    const wrapper = await mountRef(props);

    expect(toggle(wrapper).attributes("id")).toBe("r");
    expect(wrapper.find('input[type="radio"]').exists()).toBe(false);
    expect(wrapper.find('input[type="checkbox"]').exists()).toBe(false);
    expect(
      wrapper.find('ul[role="listbox"]').attributes("aria-multiselectable")
    ).toBe(props.isArray ? "true" : undefined);
  });

  it("renders radio and checkbox groups at or below the limit", async () => {
    tableRows = ALL_ROWS.slice(0, 6);
    const single = await mountRef({ isArray: false, limit: 20 });
    const multiple = await mountRef({ isArray: true, limit: 20 });

    expect(single.find("#r-radio-group").exists()).toBe(true);
    expect(single.find('button[role="combobox"]').exists()).toBe(false);
    expect(multiple.find("#r-checkbox-group").exists()).toBe(true);
    expect(multiple.find('button[role="combobox"]').exists()).toBe(false);
  });

  it("a limit above 20 still renders every option as a group", async () => {
    tableRows = ALL_ROWS.slice(0, 25);
    const wrapper = await mountRef({ isArray: true, limit: 30 });

    expect(wrapper.findAll('input[type="checkbox"]')).toHaveLength(25);
    expect(wrapper.find('button[role="combobox"]').exists()).toBe(false);
  });

  it("a limit above 20 with more rows than the limit pages the listbox by 20", async () => {
    const reachEnd = stubObserver();
    const wrapper = await mountRef({ limit: 30 });

    expect(optionTexts(wrapper)).toEqual(labels(1, 20));
    await reachEnd();
    expect(pageQueries().at(-1)).toMatchObject({ limit: 20, offset: 20 });
  });

  it("loads a first page of 20 rows", async () => {
    const wrapper = await mountRef({ limit: 5 });

    expect(pageQueries()).toEqual([
      expect.objectContaining({ limit: 20, offset: 0 }),
    ]);
    expect(optionTexts(wrapper)).toEqual(labels(1, 20));
  });

  it("each next page starts after the last row loaded, with no row skipped", async () => {
    const reachEnd = stubObserver();
    const wrapper = await mountRef({ limit: 5 });

    await reachEnd();
    expect(pageQueries().at(-1)).toMatchObject({ limit: 20, offset: 20 });
    expect(optionTexts(wrapper)).toEqual(labels(1, 40));

    await reachEnd();
    expect(pageQueries().at(-1)).toMatchObject({ limit: 20, offset: 40 });
    expect(optionTexts(wrapper)).toEqual(labels(1, 45));
  });

  it("fetches nothing once every row is loaded", async () => {
    const reachEnd = stubObserver();
    tableRows = ALL_ROWS.slice(0, 25);
    await mountRef({ limit: 5 });
    await reachEnd();
    const callsAfterLastPage = fetchTableData.mock.calls.length;

    await reachEnd();

    expect(fetchTableData.mock.calls).toHaveLength(callsAfterLastPage);
  });

  it("search refetches from offset 0 with the search terms", async () => {
    const wrapper = await mountRef({ limit: 5 });
    await toggle(wrapper).trigger("click");
    await wrapper.find('input[type="search"]').setValue("Row 4");
    await flushPromises();

    expect(pageQueries().at(-1)).toMatchObject({
      limit: 20,
      offset: 0,
      searchTerms: "Row 4",
    });
    expect(optionTexts(wrapper)).toEqual(["Row 4", ...labels(40, 45)]);
  });

  it("a response that arrives after a newer one is discarded", async () => {
    const wrapper = await mountRef({ limit: 5 });
    await toggle(wrapper).trigger("click");
    let resolveOlder: (value: unknown) => void = () => {};
    fetchTableData.mockImplementationOnce(
      () => new Promise((resolve) => (resolveOlder = resolve))
    );
    await wrapper.find('input[type="search"]').setValue("Row 4");
    await wrapper.find('input[type="search"]').setValue("Row 41");
    await flushPromises();

    resolveOlder({ rows: ALL_ROWS.slice(3, 4), count: 1 });
    await flushPromises();

    expect(optionTexts(wrapper)).toEqual(["Row 41"]);
  });

  it("load-more after a search keeps the search terms", async () => {
    const reachEnd = stubObserver();
    const wrapper = await mountRef({ limit: 5 });
    await toggle(wrapper).trigger("click");
    await wrapper.find('input[type="search"]').setValue("Row");
    await flushPromises();

    await reachEnd();

    expect(pageQueries().at(-1)).toMatchObject({
      offset: 20,
      searchTerms: "Row",
    });
    expect(optionTexts(wrapper)).toEqual(labels(1, 40));
  });

  it("emits the primary key of the picked row", async () => {
    const wrapper = await mountRef({ limit: 5 });
    await toggle(wrapper).trigger("click");
    await wrapper.findAll('li[role="option"]')[2]!.trigger("click");
    await flushPromises();

    expect(wrapper.emitted("update:modelValue")).toEqual([[{ id: "r3" }]]);
    expect(toggle(wrapper).text()).toBe("Row 3");
  });

  it("emits the primary keys of all picked rows, in pick order", async () => {
    const wrapper = await mountRef({ isArray: true, limit: 5 });
    await toggle(wrapper).trigger("click");
    await wrapper.findAll('li[role="option"]')[4]!.trigger("click");
    await flushPromises();
    await wrapper.findAll('li[role="option"]')[1]!.trigger("click");
    await flushPromises();

    expect(wrapper.emitted("update:modelValue")).toEqual([
      [[{ id: "r5" }]],
      [[{ id: "r5" }, { id: "r2" }]],
    ]);
    expect(chipTexts(wrapper)).toEqual(["Row 5", "Row 2"]);
  });

  it("shows a chip with its label for a selected row outside the loaded page", async () => {
    const wrapper = await mountRef({
      isArray: true,
      limit: 5,
      modelValue: [{ id: "r40" }],
    });

    expect(chipTexts(wrapper)).toEqual(["Row 40"]);
    expect(optionTexts(wrapper)).not.toContain("Row 40");
  });

  it("a cross removes the row and emits the remaining keys", async () => {
    const wrapper = await mountRef({
      isArray: true,
      limit: 5,
      modelValue: [{ id: "r2" }, { id: "r40" }],
    });
    await wrapper.find('button[aria-label="Remove Row 2"]').trigger("click");
    await flushPromises();

    expect(wrapper.emitted("update:modelValue")).toEqual([[[{ id: "r40" }]]]);
  });

  it("Clear empties a single select to null and a multiple select to []", async () => {
    const single = await mountRef({ limit: 5, modelValue: { id: "r2" } });
    const multiple = await mountRef({
      id: "m",
      isArray: true,
      limit: 5,
      modelValue: [{ id: "r2" }],
    });
    await single.find("#r-listbox-clear").trigger("click");
    await multiple.find("#m-listbox-clear").trigger("click");
    await flushPromises();

    expect(single.emitted("update:modelValue")).toEqual([[null]]);
    expect(multiple.emitted("update:modelValue")).toEqual([[[]]]);
  });
});

describe("Ref, rows that share a label", () => {
  const TWINS = [
    { id: "d1", name: "Twin" },
    { id: "d2", name: "Twin" },
  ];
  const OTHER = { id: "x", name: "Other" };
  const checked = (wrapper: Wrapper) =>
    wrapper
      .findAll('input[type="checkbox"]')
      .filter((box) => (box.element as HTMLInputElement).checked);
  async function pickInGroup(wrapper: Wrapper, index: number) {
    const input = wrapper.findAll("input[type=radio], input[type=checkbox]")[
      index
    ]!;
    (input.element as HTMLInputElement).checked = true;
    await input.trigger("input");
    await input.trigger("change");
    await flushPromises();
  }
  const picks = [
    ["radio group", { isArray: false, limit: 20 }],
    ["checkbox group", { isArray: true, limit: 20 }],
    ["single listbox", { isArray: false, limit: 1 }],
    ["multiple listbox", { isArray: true, limit: 1 }],
  ] as const;

  beforeEach(() => {
    tableRows = [...TWINS];
  });

  it.each(picks)("shows both rows as options in the %s", async (_t, props) => {
    const wrapper = await mountRef(props);

    expect(
      props.limit === 1
        ? optionTexts(wrapper)
        : wrapper.findAll('input[type="radio"], input[type="checkbox"]')
    ).toHaveLength(2);
  });

  it.each(picks)(
    "emits the key of the row picked in the %s",
    async (_t, props) => {
      for (const [index, id] of ["d1", "d2"].entries()) {
        const wrapper = await mountRef(props);
        if (props.limit === 1) {
          await toggle(wrapper).trigger("click");
          await wrapper.findAll('li[role="option"]')[index]!.trigger("click");
          await flushPromises();
        } else {
          await pickInGroup(wrapper, index);
        }

        expect(wrapper.emitted("update:modelValue")).toEqual([
          [props.isArray ? [{ id }] : { id }],
        ]);
      }
    }
  );

  it("a deselect in the checkbox group emits the keys of the remaining rows", async () => {
    tableRows = [...TWINS, OTHER];
    const wrapper = await mountRef({
      isArray: true,
      modelValue: [{ id: "d1" }, { id: "d2" }, { id: "x" }],
    });
    const first = wrapper.findAll('input[type="checkbox"]')[0]!;
    (first.element as HTMLInputElement).checked = false;
    await first.trigger("change");
    await flushPromises();

    expect(wrapper.emitted("update:modelValue")).toEqual([
      [[{ id: "d2" }, { id: "x" }]],
    ]);
  });

  it("reopens a record with three rows and removes the third", async () => {
    tableRows = [...TWINS, OTHER];
    const model = [{ id: "d1" }, { id: "d2" }, { id: "x" }];
    const listbox = await mountRef({
      isArray: true,
      limit: 1,
      modelValue: model,
    });
    const group = await mountRef({ isArray: true, modelValue: model });

    expect(chipTexts(listbox)).toEqual(["Twin", "Twin", "Other"]);
    expect(checked(group)).toHaveLength(3);

    await listbox.find('button[aria-label="Remove Other"]').trigger("click");
    const third = group.findAll('input[type="checkbox"]')[2]!;
    (third.element as HTMLInputElement).checked = false;
    await third.trigger("change");
    await flushPromises();

    const remaining = [[[{ id: "d1" }, { id: "d2" }]]];
    expect(listbox.emitted("update:modelValue")).toEqual(remaining);
    expect(group.emitted("update:modelValue")).toEqual(remaining);
  });
});

describe("Ref, details of an option in a radio or checkbox group", () => {
  const detailsButtons = (wrapper: Wrapper) =>
    wrapper.findAll('button[id^="r-details-"]');

  it.each([
    ["radio", false],
    ["checkbox", true],
  ])("%s group: every option has a details button", async (_, isArray) => {
    tableRows = ALL_ROWS.slice(0, 3);
    const wrapper = await mountRef({ isArray });

    expect(detailsButtons(wrapper).map((button) => button.text())).toEqual([
      "Show details of Row 1",
      "Show details of Row 2",
      "Show details of Row 3",
    ]);
  });

  it.each([
    ["radio", false],
    ["checkbox", true],
  ])(
    "%s group: the details button opens the details of that row without selecting it",
    async (_, isArray) => {
      tableRows = ALL_ROWS.slice(0, 3);
      const wrapper = await mountRef({ isArray });

      await detailsButtons(wrapper)[1]!.trigger("click");

      const modal = wrapper.findComponent(InputRefRowDetailsModal);
      expect(modal.props("rowKey")).toEqual({ id: "r2" });
      expect(modal.props("title")).toBe("Row 2");
      expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    }
  );

  it("the listbox has no details buttons", async () => {
    const wrapper = await mountRef({ limit: 0 });

    expect(detailsButtons(wrapper)).toHaveLength(0);
  });
});

describe("Ref, columns in the listbox", () => {
  const headerCells = (wrapper: Wrapper) =>
    wrapper
      .findAll('div[aria-hidden="true"].sticky span.truncate')
      .map((cell) => cell.text());
  const optionCells = (wrapper: Wrapper) =>
    wrapper
      .findAll('ul[role="listbox"] li[role="option"]')
      .map((option) =>
        option.findAll("span.truncate").map((cell) => cell.text())
      );

  beforeEach(() => {
    refTable.metadata = {
      id: "Patient",
      label: "Patient",
      columns: [
        { id: "id", label: "Id", columnType: "STRING", key: 1 },
        { id: "name", label: "Name", columnType: "STRING" },
        { id: "birthDate", label: "Birth date", columnType: "DATE" },
      ],
    };
    tableRows = [
      { id: "p1", name: "Alice", birthDate: "1980-01-01" },
      { id: "p2", name: "Bob", birthDate: "1990-02-02" },
    ] as typeof ALL_ROWS;
  });

  it("shows the label, then the configured columns that are not in the label", async () => {
    const wrapper = await mountRef({
      limit: 0,
      refColumns: ["name", "birthDate"],
    });

    expect(headerCells(wrapper)).toEqual(["Patient", "Birth date"]);
    expect(optionCells(wrapper)).toEqual([
      ["Alice", "1980-01-01"],
      ["Bob", "1990-02-02"],
    ]);
  });

  it("shows only the label when no columns are configured", async () => {
    const wrapper = await mountRef({ limit: 0 });

    expect(headerCells(wrapper)).toEqual([]);
    expect(optionTexts(wrapper)).toEqual(["Alice", "Bob"]);
  });
});

describe("Ref, add a row to the referenced table", () => {
  const NEW_ROW = { id: "new", name: "New row" };
  const addButton = (wrapper: Wrapper) => wrapper.find("#r-add");

  async function addRow(wrapper: Wrapper) {
    tableRows = [...tableRows, NEW_ROW];
    await addButton(wrapper).trigger("click");
    await wrapper.find("#save-added-row").trigger("click");
    await flushPromises();
  }

  it("offers no add button without insert permission on the referenced table", async () => {
    const wrapper = await mountRef();

    expect(addButton(wrapper).exists()).toBe(false);
  });

  it("offers no add button when the input is disabled", async () => {
    refTablePermission.canInsert = true;
    const wrapper = await mountRef({ disabled: true });

    expect(addButton(wrapper).exists()).toBe(false);
  });

  it("opens the add form for the schema of the referenced table", async () => {
    refTablePermission.canInsert = true;
    const wrapper = await mountRef({ refSchemaId: "other-schema" });

    expect(addButton(wrapper).text()).toBe("Add Mock label");
    await addButton(wrapper).trigger("click");

    expect(wrapper.find("#save-added-row").attributes("data-schema")).toBe(
      "other-schema"
    );
  });

  it("selects the added row in a single select", async () => {
    refTablePermission.canInsert = true;
    const wrapper = await mountRef({ limit: 5, modelValue: { id: "r2" } });

    await addRow(wrapper);

    expect(wrapper.emitted("update:modelValue")).toEqual([[{ id: "new" }]]);
    expect(toggle(wrapper).text()).toBe("New row");
    expect(wrapper.find("#save-added-row").exists()).toBe(false);
  });

  it("adds the added row to the selection of a multiple select", async () => {
    refTablePermission.canInsert = true;
    const wrapper = await mountRef({
      isArray: true,
      limit: 5,
      modelValue: [{ id: "r2" }],
    });

    await addRow(wrapper);

    expect(wrapper.emitted("update:modelValue")).toEqual([
      [[{ id: "r2" }, { id: "new" }]],
    ]);
    expect(chipTexts(wrapper)).toEqual(["Row 2", "New row"]);
  });

  it("shows the added row as a checked option when the table had no rows", async () => {
    refTablePermission.canInsert = true;
    tableRows = [];
    const wrapper = await mountRef({ isArray: false });

    await addRow(wrapper);

    const radio = wrapper.find('input[type="radio"]');
    expect((radio.element as HTMLInputElement).checked).toBe(true);
  });
});
