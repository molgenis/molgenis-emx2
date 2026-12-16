import { enableAutoUnmount, flushPromises, mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearNuxtData } from "#app";
import type {
  IColumn,
  IRow,
  ISchemaMetaData,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import DisplayRecord from "../../../../app/components/display/Record.vue";
import DisplayRecords from "../../../../app/components/display/Records.vue";
import RecordsTable from "../../../../app/components/display/records/Table.vue";
import RecordsCards from "../../../../app/components/display/records/Cards.vue";
import RecordsList from "../../../../app/components/display/records/List.vue";
import RecordsLinks from "../../../../app/components/display/records/Links.vue";
import RecordsBullets from "../../../../app/components/display/records/Bullets.vue";
import { NESTED_LIST_LIMIT } from "../../../../app/utils/deriveRecordQuery";
import type { ColumnDisplay } from "../../../../../metadata-utils/src/types";

enableAutoUnmount(afterEach);

const fetchTableDataMock = vi.fn();
const fetchTableMetadataMock = vi.fn();

const fetchMetadataMock = vi.fn();

vi.mock("../../../../app/composables/fetchMetadata", () => ({
  default: (...args: unknown[]) => fetchMetadataMock(...args),
}));

function serve(schema: ISchemaMetaData, ...others: ISchemaMetaData[]): string {
  const schemas = [schema, ...others];
  fetchMetadataMock.mockImplementation(async (schemaId: string) => {
    const found = schemas.find((candidate) => candidate.id === schemaId);
    if (!found) {
      throw new Error(`no schema ${schemaId}`);
    }
    return found;
  });
  return schema.id;
}

vi.mock("../../../../app/composables/fetchTableData", () => ({
  default: (...args: unknown[]) => fetchTableDataMock(...args),
}));

vi.mock("../../../../app/composables/fetchTableMetadata", () => ({
  default: (...args: unknown[]) => fetchTableMetadataMock(...args),
}));

const petColumns: IColumn[] = [
  { id: "name", label: "Name", columnType: "STRING", key: 1 },
];

const nameColumn: IColumn = {
  id: "name",
  label: "Name",
  columnType: "STRING",
  key: 1,
};
const speciesColumn: IColumn = {
  id: "species",
  label: "Species",
  columnType: "STRING",
};
const petsColumn: IColumn = {
  id: "pets",
  label: "Pets",
  columnType: "REFBACK",
  refTableId: "Pet",
  refSchemaId: "test-schema",
  refBackId: "owner",
  refLabelDefault: "${name}",
};

const row: IRow = {
  name: "Alice",
  species: "human",
  pets: [{ name: "Bird 0" }, { name: "Bird 1" }],
};

const layouts = {
  TABLE: RecordsTable,
  CARDS: RecordsCards,
  LIST: RecordsList,
  LINKS: RecordsLinks,
  BULLETS: RecordsBullets,
} as const;

const petTable: ITableMetaData = {
  id: "Pet",
  name: "Pet",
  label: "Pet",
  schemaId: "test-schema",
  tableType: "DATA",
  columns: petColumns,
};

function schemaOf(...tables: ITableMetaData[]): ISchemaMetaData {
  return {
    id: "test-schema",
    label: "test",
    tables: [
      {
        id: "Owner",
        name: "Owner",
        label: "Owner",
        schemaId: "test-schema",
        tableType: "DATA",
        columns: [nameColumn, speciesColumn, petsColumn],
      },
      ...tables,
    ],
  };
}

function mountRecord(
  columns: IColumn[],
  recordRow: IRow,
  layout: ColumnDisplay | null = "LIST"
) {
  return mount(DisplayRecord, {
    props: {
      columns: columns.map((column) =>
        column.id === "pets" && layout ? { ...column, display: layout } : column
      ),
      row: recordRow,
      tableId: "Owner",
      schemaId: serve(schemaOf()),
      showTableOfContents: false,
    },
  });
}

describe("DisplayRecord nested lists", () => {
  beforeEach(() => {
    clearNuxtData();
    fetchTableDataMock.mockReset();
    fetchTableMetadataMock.mockReset();
    fetchTableMetadataMock.mockResolvedValue({
      id: "Pet",
      columns: petColumns,
    });
    fetchTableDataMock.mockResolvedValue({
      rows: [{ name: "Bird 0" }, { name: "Bird 1" }],
      count: 2,
    });
  });

  it.each(Object.entries(layouts))(
    "renders a %s list in its own block, titled with the column label",
    async (layout, component) => {
      const wrapper = mountRecord(
        [nameColumn, speciesColumn, petsColumn],
        row,
        layout as ColumnDisplay
      );
      await flushPromises();

      const terms = wrapper.findAll("dt").map((term) => term.text());
      expect(terms).toEqual(["Name", "Species"]);
      const block = wrapper
        .findAll("section")
        .find((section) =>
          section.findAll("h3").some((title) => title.text() === "Pets")
        );
      const list = block?.findComponent(component);
      expect(list?.exists()).toBe(true);
      expect(list?.text()).toContain("Bird 0");
    }
  );

  it("keeps the column order: fields, the list block, then the fields after it", async () => {
    const wrapper = mountRecord([nameColumn, petsColumn, speciesColumn], row);
    await flushPromises();

    const blocks = wrapper.findAll("section");
    expect(blocks).toHaveLength(3);
    expect(blocks[0]?.text()).toContain("Alice");
    expect(blocks[1]?.get("h3").text()).toBe("Pets");
    expect(blocks[1]?.text()).toContain("Bird 0");
    expect(blocks[2]?.find("h3").exists()).toBe(false);
  });

  it("labels a lone field in a block that no heading names", async () => {
    const wrapper = mountRecord([nameColumn, petsColumn, speciesColumn], row);
    await flushPromises();

    const blocks = wrapper.findAll("section");
    expect(blocks[0]?.get("dt").text()).toBe("Name");
    expect(blocks[0]?.get("dd").text()).toContain("Alice");
    expect(blocks[2]?.get("dt").text()).toBe("Species");
    expect(blocks[2]?.get("dd").text()).toContain("human");
  });

  it("filters a REF_ARRAY list by every ref value of the record, past the page size", async () => {
    const friendsColumn: IColumn = {
      id: "friends",
      label: "Friends",
      columnType: "REF_ARRAY",
      refTableId: "Pet",
      refSchemaId: "test-schema",
      display: "LIST",
    };
    const names = Array.from(
      { length: NESTED_LIST_LIMIT + 5 },
      (_, index) => `Bird ${index}`
    );
    mount(DisplayRecord, {
      props: {
        columns: [nameColumn, friendsColumn],
        row: {
          name: "Alice",
          friends: names.map((name) => ({ name })),
        },
        tableId: "Owner",
        schemaId: serve(schemaOf(petTable)),
        showTableOfContents: false,
      },
    });
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenCalledWith(
      "test-schema",
      "Pet",
      expect.objectContaining({
        filter: { _or: names.map((name) => ({ name: { equals: name } })) },
      })
    );
  });

  it("shows no list when the record lacks part of its key, as the filter would match every row", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    mountRecord([petsColumn], { species: row.species, pets: row.pets });
    await flushPromises();

    expect(fetchTableDataMock).not.toHaveBeenCalled();
    expect(warn).toHaveBeenCalledWith(
      "List pets shows as a plain value:",
      expect.any(Error)
    );
    warn.mockRestore();
  });

  it("shows a list field only once its list has loaded, never first as a plain value", async () => {
    const wrapper = mountRecord([nameColumn, petsColumn], row);

    expect(wrapper.text()).toContain("Alice");
    expect(wrapper.text()).not.toContain("Pets");
    expect(wrapper.text()).not.toContain("Bird 0");

    await flushPromises();

    expect(wrapper.findComponent(RecordsList).text()).toContain("Bird 0");
  });

  it("refilters the nested list when the record shows another row", async () => {
    const wrapper = mountRecord([nameColumn, petsColumn], row);
    await flushPromises();

    await wrapper.setProps({ row: { ...row, name: "Bob" } });
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenLastCalledWith(
      "test-schema",
      "Pet",
      expect.objectContaining({
        filter: { owner: { equals: [{ name: "Bob" }] } },
      })
    );
  });

  it("hides a column with the HIDDEN display from the record, label and value", async () => {
    const wrapper = mountRecord(
      [nameColumn, { ...speciesColumn, display: "HIDDEN" }, petsColumn],
      row
    );
    await flushPromises();

    expect(wrapper.text()).toContain("Alice");
    expect(wrapper.get("h3").text()).toBe("Pets");
    expect(wrapper.text()).not.toContain("Species");
    expect(wrapper.text()).not.toContain("human");
  });

  it("filters the nested list to the rows that point back at this record", async () => {
    mountRecord([nameColumn, speciesColumn, petsColumn], row);
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenCalledWith(
      "test-schema",
      "Pet",
      expect.objectContaining({
        filter: { owner: { equals: [{ name: "Alice" }] } },
      })
    );
  });

  it("filters the nested list on the table's key columns when the shown columns hide the key", async () => {
    mount(DisplayRecord, {
      props: {
        columns: [speciesColumn, { ...petsColumn, display: "LIST" }],
        tableId: "Owner",
        schemaId: serve({
          id: "test-schema",
          label: "test",
          tables: [
            {
              id: "Owner",
              name: "Owner",
              label: "Owner",
              schemaId: "test-schema",
              tableType: "DATA",
              columns: [nameColumn, speciesColumn, petsColumn],
            },
          ],
        }),
        row,
        showTableOfContents: false,
      },
    });
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenCalledWith(
      "test-schema",
      "Pet",
      expect.objectContaining({
        filter: { owner: { equals: [{ name: "Alice" }] } },
      })
    );
  });

  it("finds the record's key in the table named by tableId, not in another table that shares its shown columns", async () => {
    const table = (id: string, columns: IColumn[]) => ({
      id,
      name: id,
      label: id,
      schemaId: "test-schema",
      tableType: "DATA" as const,
      columns,
    });
    mount(DisplayRecord, {
      props: {
        columns: [
          { ...nameColumn, key: undefined },
          { ...petsColumn, display: "LIST" },
        ],
        tableId: "Owner",
        schemaId: serve({
          id: "test-schema",
          label: "test",
          tables: [
            table("Tag", [
              { id: "code", label: "Code", columnType: "STRING", key: 1 },
              { ...nameColumn, key: undefined },
              petsColumn,
            ]),
            table("Owner", [nameColumn, speciesColumn, petsColumn]),
          ],
        }),
        row,
        showTableOfContents: false,
      },
    });
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenCalledWith(
      "test-schema",
      "Pet",
      expect.objectContaining({
        filter: { owner: { equals: [{ name: "Alice" }] } },
      })
    );
  });

  it("trims a REF inside the record's composite key to its target's key columns", async () => {
    const table = (id: string, columns: IColumn[]) => ({
      id,
      name: id,
      label: id,
      schemaId: "test-schema",
      tableType: "DATA" as const,
      columns,
    });
    const resourceColumn: IColumn = {
      id: "resource",
      label: "Resource",
      columnType: "REF",
      key: 1,
      refTableId: "Resource",
      refSchemaId: "test-schema",
    };
    mount(DisplayRecord, {
      props: {
        columns: [{ ...petsColumn, display: "LIST" }],
        tableId: "Owner",
        schemaId: serve({
          id: "test-schema",
          label: "test",
          tables: [
            table("Resource", [
              { id: "id", label: "Id", columnType: "STRING", key: 1 },
              { id: "description", label: "D", columnType: "STRING" },
            ]),
            table("Owner", [resourceColumn, nameColumn, petsColumn]),
          ],
        }),
        row: {
          resource: { id: "r1", description: "long text" },
          name: "Alice",
          pets: [{ name: "Bird 0" }],
        },
        showTableOfContents: false,
      },
    });
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenCalledWith(
      "test-schema",
      "Pet",
      expect.objectContaining({
        filter: {
          owner: { equals: [{ resource: { id: "r1" }, name: "Alice" }] },
        },
      })
    );
  });

  it("renders a display column as a plain value, and fetches no list, without a schema and tableId", async () => {
    const wrapper = mount(DisplayRecord, {
      props: {
        columns: [nameColumn, { ...petsColumn, display: "LIST" }],
        row,
        showTableOfContents: false,
      },
    });
    await flushPromises();

    expect(fetchTableDataMock).not.toHaveBeenCalled();
    expect(wrapper.findComponent(RecordsList).exists()).toBe(false);
  });

  it("filters a REF_ARRAY list by the key columns of its ref values, not by file or null display columns beside them", async () => {
    const friendsColumn: IColumn = {
      id: "friends",
      label: "Friends",
      columnType: "REF_ARRAY",
      refTableId: "Pet",
      refSchemaId: "test-schema",
      display: "LIST",
    };
    mount(DisplayRecord, {
      props: {
        columns: [nameColumn, friendsColumn],
        row: {
          name: "Alice",
          friends: [
            {
              name: "Bird 0",
              photo: { id: "f1", filename: "a.png" },
              nick: null,
            },
          ],
        },
        tableId: "Owner",
        schemaId: serve(schemaOf(petTable)),
        showTableOfContents: false,
      },
    });
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenCalledWith(
      "test-schema",
      "Pet",
      expect.objectContaining({
        filter: { _or: [{ name: { equals: "Bird 0" } }] },
      })
    );
  });

  it("filters a REF_ARRAY list to the rows named by the ref values, key by key", async () => {
    const friendsColumn: IColumn = {
      id: "friends",
      label: "Friends",
      columnType: "REF_ARRAY",
      refTableId: "Pet",
      refSchemaId: "test-schema",
      display: "LIST",
    };
    mount(DisplayRecord, {
      props: {
        columns: [nameColumn, friendsColumn],
        row: {
          name: "Alice",
          friends: [{ name: "Bird 0" }, { name: "Bird 1" }],
        },
        tableId: "Owner",
        schemaId: serve(schemaOf(petTable)),
        showTableOfContents: false,
      },
    });
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenCalledWith(
      "test-schema",
      "Pet",
      expect.objectContaining({
        filter: {
          _or: [{ name: { equals: "Bird 0" } }, { name: { equals: "Bird 1" } }],
        },
      })
    );
  });

  it("passes the ref column's display to the list as its layout", async () => {
    const wrapper = mountRecord(
      [nameColumn, speciesColumn, petsColumn],
      row,
      "CARDS"
    );
    await flushPromises();

    expect(wrapper.findComponent(DisplayRecords).props("layout")).toEqual(
      "CARDS"
    );
  });

  describe("a row's title in a nested list", () => {
    const visitColumns: IColumn[] = [
      { id: "ward", label: "Ward", columnType: "STRING", key: 1 },
      { id: "bed", label: "Bed", columnType: "STRING", key: 1 },
      { id: "nick", label: "Nick", columnType: "STRING" },
    ];

    function mountVisits(columns: IColumn[]) {
      fetchTableMetadataMock.mockResolvedValue({ id: "Visit", columns });
      return mount(DisplayRecord, {
        props: {
          columns: [
            nameColumn,
            {
              id: "visits",
              label: "Visits",
              columnType: "REFBACK",
              refTableId: "Visit",
              refSchemaId: "test-schema",
              refBackId: "owner",
              refLabelDefault: "${ward}/${bed}",
              display: "LIST",
            },
          ],
          row: {
            name: "Alice",
            visits: [{ ward: "A", bed: "1", nick: "Tweety" }],
          },
          tableId: "Owner",
          schemaId: serve(
            schemaOf({
              id: "Visit",
              name: "Visit",
              label: "Visit",
              schemaId: "test-schema",
              tableType: "DATA",
              columns,
            })
          ),
          showTableOfContents: false,
        },
      });
    }

    beforeEach(() => {
      fetchTableDataMock.mockResolvedValue({
        rows: [{ ward: "A", bed: "1", nick: "Tweety" }],
        count: 1,
      });
    });

    it("is the column's refLabel when the table has no TITLE display, composite key included", async () => {
      const wrapper = mountVisits(visitColumns);
      await flushPromises();

      expect(wrapper.findComponent(RecordsList).find("h4").text()).toBe("A/1");
    });

    it("is the TITLE display column when the table has one, not the refLabel", async () => {
      const wrapper = mountVisits(
        visitColumns.map((column) =>
          column.id === "nick" ? { ...column, display: "TITLE" } : column
        )
      );
      await flushPromises();

      expect(wrapper.findComponent(RecordsList).find("h4").text()).toBe(
        "Tweety"
      );
    });
  });

  it("renders a section whose only field is a list without the list label", async () => {
    const wrapper = mountRecord([petsColumn], {
      name: row.name,
      pets: row.pets,
    });
    await flushPromises();

    const section = wrapper.get("section");
    expect(section.find("dl").exists()).toBe(false);
    expect(section.findComponent(RecordsList).text()).toContain("Bird 0");
  });

  it.each([
    ["an empty array", []],
    ["null, as the backend returns an empty selected list", null],
  ])(
    "drops a configured list whose fetched value is %s: no list, no label",
    async (_, empty) => {
      const wrapper = mountRecord([nameColumn, speciesColumn, petsColumn], {
        ...row,
        pets: empty,
      });
      await flushPromises();

      expect(wrapper.findComponent(RecordsList).exists()).toBe(false);
      expect(wrapper.find("h4").exists()).toBe(false);
      expect(fetchTableDataMock).not.toHaveBeenCalled();
    }
  );

  it("drops an empty list before grouping, so a section holding only it disappears", async () => {
    const wrapper = mountRecord([petsColumn], {
      pets: [],
    });
    await flushPromises();

    expect(wrapper.find("section").exists()).toBe(false);
  });

  it("renders a column without a config entry as today", async () => {
    const wrapper = mountRecord(
      [nameColumn, speciesColumn, petsColumn],
      row,
      null
    );
    await flushPromises();

    expect(wrapper.find("h4").exists()).toBe(false);
    expect(wrapper.get("dl").text()).toContain("Pets");
    expect(fetchTableDataMock).not.toHaveBeenCalled();
  });

  describe("a click inside a nested list", () => {
    const ownerColumn: IColumn = {
      id: "owner",
      label: "Owner",
      columnType: "REF",
      refTableId: "Owner",
      refSchemaId: "test-schema",
      refLabelDefault: "${name}",
    };

    function mountClickable(layout: ColumnDisplay) {
      const onValueClick = vi.fn();
      const wrapper = mount(DisplayRecord, {
        props: {
          columns: [nameColumn, { ...petsColumn, display: layout }],
          row,
          tableId: "Owner",
          schemaId: serve(schemaOf()),
          showTableOfContents: false,
          onValueClick,
        },
      });
      return { wrapper, onValueClick };
    }

    it.each(Object.keys(layouts))(
      "hands the clicked row of a %s list to onValueClick with the list column",
      async (layout) => {
        const { wrapper, onValueClick } = mountClickable(
          layout as ColumnDisplay
        );
        await flushPromises();

        const title = wrapper
          .findAll("button")
          .find((button) => button.text() === "Bird 0");
        await title?.trigger("click");

        expect(onValueClick).toHaveBeenCalledWith({
          metadata: expect.objectContaining({ id: "pets", display: layout }),
          data: expect.objectContaining({ name: "Bird 0" }),
        });
      }
    );

    it("hands a ref inside a row to onValueClick", async () => {
      fetchTableMetadataMock.mockResolvedValue({
        id: "Pet",
        columns: [...petColumns, ownerColumn],
      });
      fetchTableDataMock.mockResolvedValue({
        rows: [{ name: "Bird 0", owner: { name: "Alice" } }],
        count: 1,
      });
      const { wrapper, onValueClick } = mountClickable("TABLE");
      await flushPromises();

      const ownerButton = wrapper
        .findAll("td button")
        .find((button) => button.text() === "Alice");
      await ownerButton?.trigger("click");

      expect(onValueClick).toHaveBeenCalledWith({
        metadata: expect.objectContaining({ id: "owner" }),
        data: { name: "Alice" },
      });
    });

    it("renders the row title as text when nobody listens for clicks", async () => {
      const wrapper = mountRecord([nameColumn, petsColumn], row, "LIST");
      await flushPromises();

      expect(wrapper.get("h4").text()).toBe("Bird 0");
      expect(wrapper.find("h4 button").exists()).toBe(false);
    });
  });
});
