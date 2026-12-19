import { mountSuspended } from "@nuxt/test-utils/runtime";
import { flushPromises } from "@vue/test-utils";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { clearNuxtData } from "#app";
import type {
  ISchemaMetaData,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import RecordPage from "../../../../app/pages/display/record/[schemaId]/[...path].vue";
import { deriveRecordQuery } from "../../../../app/utils/deriveRecordQuery";

const fetchGraphqlMock = vi.fn();
const fetchMetadataMock = vi.fn();
const fetchTableDataMock = vi.fn();

vi.mock("../../../../app/composables/fetchGraphql", () => ({
  default: (...args: unknown[]) => fetchGraphqlMock(...args),
}));
vi.mock("../../../../app/composables/fetchMetadata", () => ({
  default: (...args: unknown[]) => fetchMetadataMock(...args),
}));
vi.mock("../../../../app/composables/fetchTableData", () => ({
  default: (...args: unknown[]) => fetchTableDataMock(...args),
}));
vi.mock("../../../../app/composables/fetchTableMetadata", () => ({
  default: () => Promise.resolve(subpopulations),
}));

const collections: ITableMetaData = {
  id: "Collections",
  name: "Collections",
  label: "Collections",
  schemaId: "demo",
  tableType: "DATA",
  columns: [
    { id: "id", label: "id", columnType: "STRING", key: 1 },
    { id: "name", label: "Name", columnType: "STRING" },
    {
      id: "subpopulations",
      label: "Subpopulations",
      columnType: "REFBACK",
      refTableId: "Subpopulations",
      refSchemaId: "demo",
      refBackId: "resource",
      display: "TABLE",
    },
  ],
};

const subpopulations: ITableMetaData = {
  id: "Subpopulations",
  name: "Subpopulations",
  label: "Subpopulations",
  schemaId: "demo",
  tableType: "DATA",
  columns: [
    {
      id: "resource",
      label: "Resource",
      columnType: "REF",
      refTableId: "Collections",
      refSchemaId: "demo",
      key: 1,
    },
    {
      id: "name",
      label: "Name",
      columnType: "STRING",
      key: 1,
      display: "TITLE",
    },
  ],
};

const schema: ISchemaMetaData = {
  id: "demo",
  label: "demo",
  tables: [collections, subpopulations],
};

async function mountAt(path: string) {
  const wrapper = await mountSuspended(RecordPage, {
    route: `/display/record/demo/${path}`,
  });
  await flushPromises();
  return wrapper;
}

function crumbs(wrapper: Awaited<ReturnType<typeof mountAt>>) {
  const desktopList = wrapper.findAll("nav[aria-label=breadcrumb] ol")[1];
  return (desktopList?.findAll("li") ?? []).map((item) => ({
    label: item.text(),
    href: item.find("a").exists() ? item.find("a").attributes("href") : null,
  }));
}

describe("record page", () => {
  beforeEach(() => {
    clearNuxtData();
    fetchGraphqlMock.mockReset();
    fetchMetadataMock.mockReset();
    fetchMetadataMock.mockResolvedValue(schema);
    fetchTableDataMock.mockReset();
    fetchTableDataMock.mockResolvedValue({ rows: [], count: 0 });
  });

  it("asks the derived query for the record with the path's key, and shows breadcrumbs where only the record links", async () => {
    fetchGraphqlMock.mockResolvedValue({
      Collections: [{ id: "c1", name: "Cohort one" }],
    });
    const wrapper = await mountAt("Collections/c1");

    expect(fetchGraphqlMock).toHaveBeenCalledWith(
      "demo",
      await deriveRecordQuery("demo", "Collections"),
      { filter: { id: { equals: "c1" } } }
    );
    expect(wrapper.text()).toContain("Cohort one");
    expect(crumbs(wrapper)).toEqual([
      { label: "Collections", href: null },
      { label: "c1", href: "/display/record/demo/Collections/c1" },
    ]);
  });

  it("says there is no record when the query finds no match and returns null for the table", async () => {
    fetchGraphqlMock.mockResolvedValue({ Collections: null });
    const wrapper = await mountAt("Collections/missing");

    expect(wrapper.text()).toContain("No record at Collections/missing.");
  });

  it("shows a Collections record's website and a contact button linking to its contact email, above the sections", async () => {
    fetchGraphqlMock.mockResolvedValue({
      Collections: [
        {
          id: "c1",
          name: "Cohort one",
          website: "https://example.org",
          contactEmail: "contact@example.org",
        },
      ],
    });
    const wrapper = await mountAt("Collections/c1");

    const intro = wrapper.get("[data-testid=record-intro]");
    expect(intro.get("a[href='https://example.org']").text()).toBe(
      "https://example.org"
    );
    expect(intro.get("a[href='mailto:contact@example.org']").text()).toContain(
      "Contact"
    );
    expect(wrapper.get("main").element.firstElementChild).toBe(
      intro.element.parentElement
    );
  });

  it("opens a nested record by the parent key and its own, with one crumb per path segment", async () => {
    fetchGraphqlMock.mockResolvedValue({
      Subpopulations: [{ resource: { id: "c1" }, name: "pop1" }],
    });
    const wrapper = await mountAt("Collections/c1/subpopulations/pop1");

    expect(fetchGraphqlMock).toHaveBeenCalledWith(
      "demo",
      expect.stringContaining("Subpopulations(filter: $filter"),
      {
        filter: {
          resource: { id: { equals: "c1" } },
          name: { equals: "pop1" },
        },
      }
    );
    expect(crumbs(wrapper)).toEqual([
      { label: "Collections", href: null },
      { label: "c1", href: "/display/record/demo/Collections/c1" },
      { label: "subpopulations", href: null },
      {
        label: "pop1",
        href: "/display/record/demo/Collections/c1/subpopulations/pop1",
      },
    ]);
  });

  it("links a row in a nested list to the parent path, the column's route and the row key", async () => {
    fetchTableDataMock.mockResolvedValue({
      rows: [{ resource: { id: "c1" }, name: "pop1" }],
      count: 1,
    });
    fetchGraphqlMock.mockResolvedValue({
      Collections: [
        {
          id: "c1",
          subpopulations: [{ resource: { id: "c1" }, name: "pop1" }],
        },
      ],
    });
    const wrapper = await mountAt("Collections/c1");

    expect(
      wrapper
        .find(
          "a[href='/display/record/demo/Collections/c1/subpopulations/pop1']"
        )
        .exists()
    ).toBe(true);
  });

  describe("a displayed list into another schema", () => {
    const withForeignList: ITableMetaData = {
      ...collections,
      columns: [
        ...collections.columns,
        {
          id: "organisationsInvolved",
          label: "Organisations",
          columnType: "REF_ARRAY",
          refTableId: "Organisations",
          refSchemaId: "other",
          refLabel: "${name}",
          refLabelDefault: "${name}",
          display: "CARDS",
        },
      ],
    };
    const other: ISchemaMetaData = {
      id: "other",
      label: "other",
      tables: [
        {
          id: "Organisations",
          name: "Organisations",
          label: "Organisations",
          schemaId: "other",
          tableType: "DATA",
          columns: [
            { id: "code", label: "Code", columnType: "STRING", key: 1 },
            { id: "name", label: "Name", columnType: "STRING" },
          ],
        },
      ],
    };

    beforeEach(() => {
      fetchGraphqlMock.mockResolvedValue({
        Collections: [
          {
            id: "c1",
            subpopulations: [{ name: "s1" }],
            organisationsInvolved: [{ code: "umcg" }],
          },
        ],
      });
    });

    it("filters on the key fields of that schema, not on the label", async () => {
      fetchMetadataMock.mockImplementation(async (schemaId: string) =>
        schemaId === "other"
          ? other
          : { ...schema, tables: [withForeignList, subpopulations] }
      );
      const wrapper = await mountAt("Collections/c1");

      expect(wrapper.find("#record-error").exists()).toBe(false);
      expect(fetchGraphqlMock.mock.calls[0]?.[1]).toContain(
        "organisationsInvolved { code }"
      );
      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "other",
        "Organisations",
        expect.objectContaining({
          filter: { _or: [{ code: { equals: "umcg" } }] },
        })
      );
    });

    it("shows the list as a plain value when that schema cannot be read", async () => {
      fetchMetadataMock.mockImplementation(async (schemaId: string) => {
        if (schemaId === "other") {
          throw new Error("no access");
        }
        return { ...schema, tables: [withForeignList, subpopulations] };
      });
      fetchGraphqlMock.mockResolvedValue({
        Collections: [
          {
            id: "c1",
            subpopulations: [{ name: "s1" }],
            organisationsInvolved: [{ name: "UMCG" }],
          },
        ],
      });
      const wrapper = await mountAt("Collections/c1");

      expect(wrapper.find("#record-error").exists()).toBe(false);
      expect(fetchGraphqlMock.mock.calls[0]?.[1]).toContain(
        "organisationsInvolved { name }"
      );
      expect(wrapper.text()).toContain("UMCG");
      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "demo",
        "Subpopulations",
        expect.anything()
      );
      expect(fetchTableDataMock).not.toHaveBeenCalledWith(
        "other",
        "Organisations",
        expect.anything()
      );
    });
  });
});
