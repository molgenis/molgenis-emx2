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
import RecordsCards from "../../../../app/components/display/records/Cards.vue";
import RecordsList from "../../../../app/components/display/records/List.vue";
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

  it("renders a CARDS list in its own block, titled with the column label", async () => {
    const wrapper = mountRecord(
      [nameColumn, speciesColumn, petsColumn],
      row,
      "CARDS"
    );
    await flushPromises();

    const terms = wrapper.findAll("dt").map((term) => term.text());
    expect(terms).toEqual(["Name", "Species"]);
    const block = wrapper
      .findAll("section")
      .find((section) =>
        section.findAll("h3").some((title) => title.text() === "Pets")
      );
    const list = block?.findComponent(RecordsCards);
    expect(list?.exists()).toBe(true);
    expect(list?.text()).toContain("Bird 0");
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
    const names = Array.from({ length: 15 }, (_, index) => `Bird ${index}`);
    mount(DisplayRecord, {
      props: {
        columns: [nameColumn, friendsColumn],
        row: {
          name: "Alice",
          friends: names.map((name, index) =>
            index === 0
              ? {
                  name,
                  photo: { id: "f1", filename: "a.png" },
                  nick: null,
                }
              : { name }
          ),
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

  it("drops a configured list whose fetched value is null, as the backend returns an empty selected list: no list, no label", async () => {
    const wrapper = mountRecord([nameColumn, speciesColumn, petsColumn], {
      ...row,
      pets: null,
    });
    await flushPromises();

    expect(wrapper.findComponent(RecordsList).exists()).toBe(false);
    expect(wrapper.find("h4").exists()).toBe(false);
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

    it("hands the clicked row of a list to onValueClick with the list column", async () => {
      const { wrapper, onValueClick } = mountClickable("CARDS");
      await flushPromises();

      const title = wrapper
        .findAll("button")
        .find((button) => button.text() === "Bird 0");
      await title?.trigger("click");

      expect(onValueClick).toHaveBeenCalledWith({
        metadata: expect.objectContaining({ id: "pets", display: "CARDS" }),
        data: expect.objectContaining({ name: "Bird 0" }),
      });
    });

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
