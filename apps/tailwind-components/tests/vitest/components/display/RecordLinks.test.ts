import { enableAutoUnmount, flushPromises, mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearNuxtData } from "#app";
import type {
  IColumn,
  ISchemaMetaData,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import DisplayRecord from "../../../../app/components/display/Record.vue";

enableAutoUnmount(afterEach);

const fetchTableDataMock = vi.fn();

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
  default: async (schemaId: string, tableId: string) => {
    const schema: ISchemaMetaData = await fetchMetadataMock(schemaId);
    return schema.tables.find((table) => table.id === tableId);
  },
}));

const visitColumns: IColumn[] = [
  { id: "pet", label: "Pet", columnType: "REF", refTableId: "Pet", key: 1 },
  { id: "date", label: "Date", columnType: "DATE", key: 1 },
  { id: "ward", label: "Ward", columnType: "STRING", key: 1, display: "TITLE" },
];

const petColumns: IColumn[] = [
  { id: "name", label: "Name", columnType: "STRING", key: 1 },
  {
    id: "visits",
    label: "Visits",
    columnType: "REFBACK",
    refTableId: "Visit",
    refSchemaId: "demo",
    refBackId: "pet",
    display: "LIST",
  },
];

const schema: ISchemaMetaData = {
  id: "demo",
  label: "demo",
  tables: [
    {
      id: "Pet",
      label: "Pet",
      name: "Pet",
      tableType: "DATA",
      schemaId: "demo",
      columns: petColumns,
    },
    {
      id: "Visit",
      label: "Visit",
      name: "Visit",
      tableType: "DATA",
      schemaId: "demo",
      columns: visitColumns,
    },
  ],
};

describe("a row in a nested list", () => {
  beforeEach(() => {
    clearNuxtData();
    fetchTableDataMock.mockReset();
    fetchTableDataMock.mockResolvedValue({
      rows: [{ pet: { name: "rex" }, date: "2020-01-02", ward: "A,1" }],
      count: 1,
    });
  });

  it("links to the parent path, the column's route and the composite key, minus the column the parent fills", async () => {
    const wrapper = mount(DisplayRecord, {
      props: {
        columns: petColumns,
        row: {
          name: "rex",
          visits: [{ pet: { name: "rex" }, date: "2020-01-02", ward: "A,1" }],
        },
        schemaId: serve(schema),
        tableId: "Pet",
        recordPath: "/display/record/demo/Pet/rex",
        showTableOfContents: false,
        config: {
          columns: {
            visits: { route: "visits" },
          },
        },
      },
      global: {
        stubs: {
          NuxtLink: { props: ["to"], template: '<a :href="to"><slot /></a>' },
        },
      },
    });
    await flushPromises();

    expect(wrapper.find("a").attributes("href")).toEqual(
      "/display/record/demo/Pet/rex/visits/2020-01-02,A!c1"
    );
  });

  it("shows a list into another schema without links, as its route belongs to this schema", async () => {
    const partners: IColumn = {
      id: "partners",
      label: "Partners",
      columnType: "REF_ARRAY",
      refTableId: "Org",
      refSchemaId: "other",
      refLabel: "${code}",
      display: "LIST",
    };
    const columns: IColumn[] = [
      { id: "name", label: "Name", columnType: "STRING", key: 1 },
      partners,
    ];
    const table = (
      id: string,
      schemaId: string,
      tableColumns: IColumn[]
    ): ITableMetaData => ({
      id,
      label: id,
      name: id,
      tableType: "DATA",
      schemaId,
      columns: tableColumns,
    });
    const demo: ISchemaMetaData = {
      id: "demo",
      label: "demo",
      tables: [table("Pet", "demo", columns)],
    };
    const other: ISchemaMetaData = {
      id: "other",
      label: "other",
      tables: [
        table("Org", "other", [
          { id: "code", label: "Code", columnType: "STRING", key: 1 },
        ]),
      ],
    };
    fetchTableDataMock.mockResolvedValue({ rows: [{ code: "o1" }], count: 1 });
    const wrapper = mount(DisplayRecord, {
      props: {
        columns,
        row: {
          name: "rex",
          partners: [{ code: "o1" }],
        },
        schemaId: serve(demo, other),
        tableId: "Pet",
        recordPath: "/display/record/demo/Pet/rex",
        showTableOfContents: false,
        config: { columns: { partners: { route: "partners" } } },
      },
      global: {
        stubs: {
          NuxtLink: { props: ["to"], template: '<a :href="to"><slot /></a>' },
        },
      },
    });
    await flushPromises();

    expect(fetchTableDataMock).toHaveBeenCalledWith(
      "other",
      "Org",
      expect.anything()
    );
    expect(wrapper.text()).toContain("o1");
    expect(wrapper.find("a").exists()).toBe(false);
  });
});
