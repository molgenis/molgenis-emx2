import { mountSuspended } from "@nuxt/test-utils/runtime";
import { flushPromises } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearNuxtData } from "#app";
import type {
  ISchemaMetaData,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import RecordPage from "../../../../app/pages/display/record/[schemaId]/[...path].vue";
import { deriveRecordQuery } from "../../../../app/utils/deriveRecordQuery";
import { stubBackend } from "../../fixtures/backend";

const fetchGraphqlMock = vi.fn();
const fetchMetadataMock = vi.fn();

vi.mock("../../../../app/composables/fetchGraphql", () => ({
  default: (...args: unknown[]) => fetchGraphqlMock(...args),
}));
vi.mock("../../../../app/composables/fetchMetadata", () => ({
  default: (...args: unknown[]) => fetchMetadataMock(...args),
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
    stubBackend([], () => ({ Collections: [{}] }));
  });

  afterEach(() => {
    vi.unstubAllGlobals();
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

  it("links a row in a nested list to the parent path, the column's route and the row key", async () => {
    stubBackend([], () => ({
      Collections: [
        {
          subpopulations: [{ resource: { id: "c1" }, name: "pop1" }],
          subpopulations_agg: { count: 1 },
        },
      ],
    }));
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

    it("asks the record's schema for the list, and the record query for the foreign key fields", async () => {
      fetchMetadataMock.mockImplementation(async (schemaId: string) =>
        schemaId === "other"
          ? other
          : { ...schema, tables: [withForeignList, subpopulations] }
      );
      const calls = stubBackend([], () => ({
        Collections: [
          {
            organisationsInvolved: [{ code: "umcg", name: "UMCG" }],
            organisationsInvolved_agg: { count: 1 },
          },
        ],
      }));
      const wrapper = await mountAt("Collections/c1");

      expect(wrapper.find("#record-error").exists()).toBe(false);
      expect(fetchGraphqlMock.mock.calls[0]?.[1]).toContain(
        "organisationsInvolved { code }"
      );
      const asked = calls.filter((call) =>
        call.query.includes("organisationsInvolved(")
      );
      expect(asked.length).toBeGreaterThan(0);
      expect(asked.map((call) => call.schemaId)).toEqual(
        asked.map(() => "demo")
      );
      expect(wrapper.text()).toContain("UMCG");
    });
  });
});
