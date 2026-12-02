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
};

const row: IRow = {
  name: "Alice",
  species: "human",
  pets: [{ name: "Bird 0" }, { name: "Bird 1" }],
  pets_agg: { count: 2 },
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
      schema: schemaOf(),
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
    "renders a %s list among fields as a field: its label a dt, the list in the matching dd",
    async (layout, component) => {
      const wrapper = mountRecord(
        [nameColumn, speciesColumn, petsColumn],
        row,
        layout as ColumnDisplay
      );
      await flushPromises();

      const section = wrapper.get("section");
      const terms = section.findAll("dt").map((term) => term.text());
      expect(terms).toEqual(["Name", "Species", "Pets"]);
      const definition = section.findAll("dd")[2];
      const list = definition?.findComponent(component);
      expect(list?.exists()).toBe(true);
      expect(list?.text()).toContain("Bird 0");
      expect(section.find("h4").exists()).toBe(false);
    }
  );

  it("renders a list at its field's position among the fields, in one definition list", async () => {
    const wrapper = mountRecord([nameColumn, petsColumn, speciesColumn], row);
    await flushPromises();

    const section = wrapper.get("section");
    expect(section.findAll("dl")).toHaveLength(1);
    const terms = section.findAll("dt").map((term) => term.text());
    const definitions = section.findAll("dd");
    expect(terms).toEqual(["Name", "Pets", "Species"]);
    expect(definitions[0]?.text()).toContain("Alice");
    expect(definitions[1]?.text()).toContain("Bird 0");
    expect(definitions[2]?.text()).toContain("human");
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
          friends_agg: { count: names.length },
        },
        tableId: "Owner",
        schema: schemaOf(petTable),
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

  it("hides a column with the INTERNAL role from the record, label and value", async () => {
    const wrapper = mountRecord(
      [nameColumn, { ...speciesColumn, role: "INTERNAL" }, petsColumn],
      row
    );
    await flushPromises();

    expect(wrapper.findAll("dt").map((term) => term.text())).toEqual([
      "Name",
      "Pets",
    ]);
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
        schema: {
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
        },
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
        schema: {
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
        },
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
        schema: {
          id: "test-schema",
          label: "test",
          tables: [
            table("Resource", [
              { id: "id", label: "Id", columnType: "STRING", key: 1 },
              { id: "description", label: "D", columnType: "STRING" },
            ]),
            table("Owner", [resourceColumn, nameColumn, petsColumn]),
          ],
        },
        row: {
          resource: { id: "r1", description: "long text" },
          name: "Alice",
          pets: [{ name: "Bird 0" }],
          pets_agg: { count: 2 },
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

  it("filters a REF_ARRAY list by the key columns of its ref values, not by file or null role columns beside them", async () => {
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
        schema: schemaOf(petTable),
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
          friends_agg: { count: 2 },
        },
        tableId: "Owner",
        schema: schemaOf(),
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
            visits_agg: { count: 1 },
          },
          tableId: "Owner",
          schema: schemaOf({
            id: "Visit",
            name: "Visit",
            label: "Visit",
            schemaId: "test-schema",
            tableType: "DATA",
            columns,
          }),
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

    it("is the column's refLabel when the table has no TITLE role, composite key included", async () => {
      const wrapper = mountVisits(visitColumns);
      await flushPromises();

      expect(wrapper.findComponent(RecordsList).find("h2").text()).toBe("A/1");
    });

    it("is the TITLE role column when the table has one, not the refLabel", async () => {
      const wrapper = mountVisits(
        visitColumns.map((column) =>
          column.id === "nick" ? { ...column, role: "TITLE" } : column
        )
      );
      await flushPromises();

      expect(wrapper.findComponent(RecordsList).find("h2").text()).toBe(
        "Tweety"
      );
    });
  });

  it("renders a section whose only field is a list without the list label", async () => {
    const wrapper = mountRecord([petsColumn], {
      pets: row.pets,
      pets_agg: row.pets_agg,
    });
    await flushPromises();

    const section = wrapper.get("section");
    expect(section.find("h4").exists()).toBe(false);
    expect(section.find("dl").exists()).toBe(false);
    expect(section.findComponent(RecordsList).text()).toContain("Bird 0");
  });

  it("drops a configured list whose count is zero: no list, no label", async () => {
    const wrapper = mountRecord([nameColumn, speciesColumn, petsColumn], {
      ...row,
      pets_agg: { count: 0 },
    });
    await flushPromises();

    expect(wrapper.findComponent(RecordsList).exists()).toBe(false);
    expect(wrapper.find("h4").exists()).toBe(false);
    expect(fetchTableDataMock).not.toHaveBeenCalled();
  });

  it.each([
    ["an empty array", []],
    ["null, as the backend returns an empty selected list", null],
  ])(
    "drops a configured list with no _agg count whose fetched value is %s",
    async (_, empty) => {
      const wrapper = mountRecord([nameColumn, petsColumn], {
        name: "Alice",
        pets: empty,
      });
      await flushPromises();

      expect(wrapper.findComponent(RecordsList).exists()).toBe(false);
      expect(fetchTableDataMock).not.toHaveBeenCalled();
    }
  );

  it("drops a zero-count list before grouping, so a section holding only it disappears", async () => {
    const wrapper = mountRecord([petsColumn], {
      pets: row.pets,
      pets_agg: { count: 0 },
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
});
