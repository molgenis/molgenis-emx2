import { enableAutoUnmount, flushPromises, mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearNuxtData } from "#app";
import type { IColumn } from "../../../../../metadata-utils/src/types";
import DisplayRecord from "../../../../app/components/display/Record.vue";
import { schemaOf, stubBackend, tableOf } from "../../fixtures/backend";

enableAutoUnmount(afterEach);

const nameColumn: IColumn = {
  id: "name",
  label: "Name",
  columnType: "STRING",
  key: 1,
};

const codeColumn: IColumn = {
  id: "code",
  label: "Code",
  columnType: "STRING",
  key: 1,
};

function partners(refSchemaId: string, refTableId: string): IColumn {
  return {
    id: "partners",
    label: "Partners",
    columnType: "REF_ARRAY",
    refTableId,
    refSchemaId,
    refLabel: "${code}",
    display: "LIST",
  };
}

function mountPet(column: IColumn) {
  return mount(DisplayRecord, {
    props: {
      columns: [nameColumn, column],
      row: { name: "rex", partners_agg: { count: 1 } },
      rowFilter: { name: { equals: "rex" } },
      schemaId: "demo",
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
}

describe("a row in a nested list", () => {
  beforeEach(() => {
    clearNuxtData();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("shows a list into another schema without links, as its route belongs to this schema", async () => {
    const calls = stubBackend(
      [
        schemaOf(
          "demo",
          tableOf("demo", "Pet", [nameColumn, partners("other", "Org")])
        ),
        schemaOf("other", tableOf("other", "Org", [codeColumn])),
      ],
      () => ({
        Pet: [{ partners: [{ code: "o1" }], partners_agg: { count: 1 } }],
      })
    );
    const wrapper = mountPet(partners("other", "Org"));
    await flushPromises();

    expect(calls.map((call) => call.schemaId)).toEqual(["demo"]);
    expect(calls[0]?.query).toContain("partners(");
    expect(wrapper.text()).toContain("o1");
    expect(wrapper.find("a").exists()).toBe(false);
  });
});
