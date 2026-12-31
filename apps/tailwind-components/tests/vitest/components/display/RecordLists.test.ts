import { enableAutoUnmount, flushPromises, mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearNuxtData } from "#app";
import type {
  ColumnDisplay,
  IColumn,
  IRow,
} from "../../../../../metadata-utils/src/types";
import DisplayRecord from "../../../../app/components/display/Record.vue";
import RecordsBullets from "../../../../app/components/display/records/Bullets.vue";
import RecordsCards from "../../../../app/components/display/records/Cards.vue";
import RecordsList from "../../../../app/components/display/records/List.vue";
import {
  schemaOf,
  stubBackend,
  tableOf,
  type IBackendCall,
} from "../../fixtures/backend";

enableAutoUnmount(afterEach);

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

function listColumn(
  id: string,
  columnType: IColumn["columnType"],
  refTableId: string,
  extra: Partial<IColumn> = {}
): IColumn {
  return {
    id,
    label: id === "pets" ? "Pets" : id,
    columnType,
    refTableId,
    refSchemaId: "test-schema",
    refLabelDefault: "${name}",
    ...extra,
  };
}

const petsColumn = listColumn("pets", "REFBACK", "Pet", { refBackId: "owner" });
const friendsColumn = listColumn("friends", "REF_ARRAY", "Pet");
const favoriteColumn = listColumn("favorite", "REF", "Pet");
const visitsColumn = listColumn("visits", "REFBACK", "Visit", {
  refBackId: "owner",
});

const ownerColumns = [
  nameColumn,
  speciesColumn,
  petsColumn,
  friendsColumn,
  favoriteColumn,
  visitsColumn,
];

const ownerRef: IColumn = {
  id: "owner",
  label: "Owner",
  columnType: "REF",
  refTableId: "Owner",
  refSchemaId: "test-schema",
  refLabelDefault: "${name}",
};

const schema = schemaOf(
  "test-schema",
  tableOf("test-schema", "Owner", ownerColumns),
  tableOf("test-schema", "Pet", [nameColumn, ownerRef]),
  tableOf("test-schema", "Visit", [
    nameColumn,
    { id: "ward", label: "Ward", columnType: "STRING", key: 1 },
    ownerRef,
  ])
);

const rowFilter = { name: { equals: "Alice" } };

const row: IRow = {
  name: "Alice",
  species: "human",
  pets_agg: { count: 2 },
  friends_agg: { count: 1 },
  favorite: { name: "Bird 0" },
  visits_agg: { count: 1 },
};

function namedRows(count: number): IRow[] {
  return Array.from({ length: count }, (_, index) => ({
    name: `Bird ${index}`,
  }));
}

function serveLists(lists: Record<string, IRow[]>): IBackendCall[] {
  return stubBackend([schema], ({ query }) => {
    const limit = Number(/limit:(\d+)/.exec(query)?.[1]);
    const offset = Number(/offset:(\d+)/.exec(query)?.[1]);
    const owner: Record<string, unknown> = {};
    for (const [column, rows] of Object.entries(lists)) {
      if (query.includes(`${column}(`)) {
        owner[column] = rows.slice(offset, offset + limit);
        owner[`${column}_agg`] = { count: rows.length };
      } else if (query.includes(`${column} {`)) {
        owner[column] = rows[0];
      }
    }
    return { Owner: [owner] };
  });
}

function mountRecord(
  columns: IColumn[],
  recordRow: IRow = row,
  display: ColumnDisplay = "LIST",
  extra: Record<string, unknown> = {}
) {
  return mount(DisplayRecord, {
    props: {
      columns: columns.map((column) =>
        column.refTableId ? { ...column, display } : column
      ),
      row: recordRow,
      tableId: "Owner",
      schemaId: "test-schema",
      showTableOfContents: false,
      rowFilter,
      ...extra,
    },
  });
}

describe("DisplayRecord nested lists", () => {
  beforeEach(() => {
    clearNuxtData();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("renders a CARDS list in its own block, titled with the column label", async () => {
    serveLists({ pets: namedRows(2) });
    const wrapper = mountRecord(
      [nameColumn, speciesColumn, petsColumn],
      row,
      "CARDS"
    );
    await flushPromises();

    const terms = wrapper.findAll("dt").map((term) => term.text());
    expect(terms).toContain("Species");
    expect(terms).not.toContain("Pets");
    const block = wrapper
      .findAll("section")
      .find((section) =>
        section.findAll("h3").some((title) => title.text() === "Pets")
      );
    const list = block?.findComponent(RecordsCards);
    expect(list?.exists()).toBe(true);
    expect(list?.text()).toContain("Bird 0");
  });

  it("renders a BULLETS list as a field: the column label as its term, the bullets as its value", async () => {
    serveLists({ pets: namedRows(2) });
    const wrapper = mountRecord(
      [nameColumn, speciesColumn, petsColumn],
      row,
      "BULLETS"
    );
    await flushPromises();

    expect(wrapper.findAll("h3").map((title) => title.text())).not.toContain(
      "Pets"
    );
    const terms = wrapper.findAll("dt");
    const petsIndex = terms.findIndex((term) => term.text() === "Pets");
    const value = wrapper.findAll("dd")[petsIndex];
    expect(value?.findComponent(RecordsBullets).exists()).toBe(true);
    expect(value?.text()).toContain("Bird 1");
  });

  it("labels a lone field in a block that no heading names", async () => {
    serveLists({ pets: namedRows(2) });
    const wrapper = mountRecord([nameColumn, petsColumn, speciesColumn]);
    await flushPromises();

    const blocks = wrapper.findAll("section");
    expect(blocks[0]?.get("dt").text()).toBe("Name");
    expect(blocks[0]?.get("dd").text()).toContain("Alice");
    expect(blocks[2]?.get("dt").text()).toBe("Species");
    expect(blocks[2]?.get("dd").text()).toContain("human");
  });

  it("asks the record's own schema for the list through the record: its key as filter, the list's key as order, one page and a count, and declares no variable typed by the listed table because the backend prefixes the type names of another schema", async () => {
    const calls = serveLists({ pets: namedRows(2) });
    mountRecord([nameColumn, petsColumn]);
    await flushPromises();

    expect(calls).toHaveLength(1);
    expect(calls[0]?.schemaId).toBe("test-schema");
    expect(calls[0]?.query).toContain(
      "Owner( filter:$filter ) { pets(limit:10, offset:0, orderby:{name:ASC}) {"
    );
    expect(calls[0]?.query).toContain("pets_agg { count }");
    expect(calls[0]?.query).toContain("query Owner( $filter:OwnerFilter )");
    expect(calls[0]?.query).not.toMatch(/Pet(Filter|orderby)/);
    expect(calls[0]?.variables).toEqual({
      filter: { name: { equals: "Alice" } },
    });
  });

  it("shows a REF_ARRAY list as long as its count says, cut to the page and not to one row", async () => {
    const calls = serveLists({ friends: namedRows(15) });
    const wrapper = mountRecord([nameColumn, friendsColumn], row, "TABLE");
    await flushPromises();

    expect(calls[0]?.query).toContain("friends(");
    expect(wrapper.findAll("tbody tr")).toHaveLength(10);
    expect(wrapper.get("p.text-pagination").text()).toBe("1 - 10 of 15");
  });

  it("shows a single REF as one row, asked without paging", async () => {
    const calls = serveLists({ favorite: namedRows(1) });
    const wrapper = mountRecord([nameColumn, favoriteColumn], row, "CARDS");
    await flushPromises();

    expect(calls[0]?.query).toContain("favorite { ");
    expect(calls[0]?.query).not.toMatch(/limit|_agg/);
    expect(wrapper.findComponent(RecordsCards).text()).toContain("Bird 0");
  });

  it("shows no list when the caller gives no rowFilter, as the nested query would match several records", async () => {
    const calls = serveLists({ pets: namedRows(2) });
    const wrapper = mountRecord([nameColumn, petsColumn], row, "LIST", {
      rowFilter: undefined,
    });
    await flushPromises();

    expect(calls).toEqual([]);
    expect(wrapper.findComponent(RecordsList).exists()).toBe(false);
  });

  it("asks through the new record when the record shows another row", async () => {
    const calls = serveLists({ pets: namedRows(2) });
    const wrapper = mountRecord([nameColumn, petsColumn]);
    await flushPromises();

    await wrapper.setProps({
      row: { ...row, name: "Bob" },
      rowFilter: { name: { equals: "Bob" } },
    });
    await flushPromises();

    expect(calls.at(-1)?.variables.filter).toEqual({
      name: { equals: "Bob" },
    });
  });

  it("hides a column with the HIDDEN display from the record, label and value", async () => {
    serveLists({ pets: namedRows(2) });
    const wrapper = mountRecord([
      nameColumn,
      { ...speciesColumn, display: "HIDDEN" },
      petsColumn,
    ]);
    await flushPromises();

    expect(wrapper.text()).toContain("Alice");
    expect(wrapper.get("h3").text()).toBe("Pets");
    expect(wrapper.text()).not.toContain("Species");
    expect(wrapper.text()).not.toContain("human");
  });

  it("drops a list whose count is 0: no list, no label, no request", async () => {
    const calls = serveLists({ pets: namedRows(2) });
    const wrapper = mountRecord([nameColumn, speciesColumn, petsColumn], {
      ...row,
      pets_agg: { count: 0 },
    });
    await flushPromises();

    expect(wrapper.findComponent(RecordsList).exists()).toBe(false);
    expect(wrapper.find("h3").exists()).toBe(false);
    expect(calls).toEqual([]);
  });

  it("drops a section that holds only empty lists, with its legend entry, and keeps one that holds other content", async () => {
    serveLists({});
    const section = (id: string): IColumn => ({
      id,
      label: id,
      columnType: "SECTION",
    });
    const wrapper = mountRecord(
      [
        nameColumn,
        section("Animals"),
        petsColumn,
        section("Misc"),
        speciesColumn,
        friendsColumn,
        section("Visiting"),
        visitsColumn,
      ],
      { ...row, pets_agg: { count: 0 }, friends_agg: { count: 0 } },
      "LIST",
      { showTableOfContents: true }
    );
    await flushPromises();

    const legend = wrapper.find("nav").findAll("a");
    expect(legend.map((link) => link.text())).toEqual([
      "Misc",
      "Visiting",
      "visits",
    ]);
    expect(wrapper.find("#Animals").exists()).toBe(false);
    expect(wrapper.get("#Misc").text()).toContain("human");
  });

  it("hands its pageSize to every list", async () => {
    const calls = serveLists({ pets: namedRows(5), visits: namedRows(5) });
    mountRecord([nameColumn, petsColumn, visitsColumn], row, "LIST", {
      pageSize: 3,
    });
    await flushPromises();

    expect(calls).toHaveLength(2);
    expect(calls.map((call) => /limit:\d+/.exec(call.query)?.[0])).toEqual([
      "limit:3",
      "limit:3",
    ]);
  });

  describe("paging through the record", () => {
    it("orders every page by the key columns of the listed table", async () => {
      const calls = serveLists({ visits: namedRows(25) });
      const wrapper = mountRecord([nameColumn, visitsColumn], row, "TABLE");
      await flushPromises();

      await wrapper.findAll("nav a").at(-1)?.trigger("click");
      await flushPromises();

      expect(
        calls.map((call) => /orderby:\{[^}]*\}/.exec(call.query)?.[0])
      ).toEqual([
        "orderby:{name:ASC, ward:ASC}",
        "orderby:{name:ASC, ward:ASC}",
      ]);
      expect(calls.at(-1)?.query).toContain("limit:10, offset:10");
    });

    it("orders every load-more batch by the key columns of the listed table", async () => {
      const calls = serveLists({ visits: namedRows(130) });
      const wrapper = mountRecord([nameColumn, visitsColumn], row, "LINKS");
      await flushPromises();

      await wrapper.find("button").trigger("click");
      await flushPromises();

      expect(
        calls.map((call) => /orderby:\{[^}]*\}/.exec(call.query)?.[0])
      ).toEqual([
        "orderby:{name:ASC, ward:ASC}",
        "orderby:{name:ASC, ward:ASC}",
      ]);
      expect(calls.at(-1)?.query).toContain("limit:50, offset:50");
    });
  });

  describe("a click inside a nested list", () => {
    function mountClickable(display: ColumnDisplay) {
      const onValueClick = vi.fn();
      const wrapper = mountRecord([nameColumn, petsColumn], row, display, {
        onValueClick,
      });
      return { wrapper, onValueClick };
    }

    it("hands the clicked row of a list to onValueClick with the list column", async () => {
      serveLists({ pets: namedRows(2) });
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
      serveLists({ pets: [{ name: "Bird 0", owner: { name: "Alice" } }] });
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
      serveLists({ pets: namedRows(2) });
      const wrapper = mountRecord([nameColumn, petsColumn]);
      await flushPromises();

      expect(wrapper.get("h4").text()).toBe("Bird 0");
      expect(wrapper.find("h4 button").exists()).toBe(false);
    });
  });
});
