import { enableAutoUnmount, flushPromises, mount } from "@vue/test-utils";
import { readdirSync } from "fs";
import { resolve } from "path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearNuxtData } from "#app";

// useAsyncData keeps a cache entry alive until its component unmounts.
enableAutoUnmount(afterEach);
import Records from "../../../../app/components/display/Records.vue";
import Pagination from "../../../../app/components/Pagination.vue";
import RecordsCards from "../../../../app/components/display/records/Cards.vue";
import RecordsList from "../../../../app/components/display/records/List.vue";
import RecordsLinks from "../../../../app/components/display/records/Links.vue";
import RecordsBullets from "../../../../app/components/display/records/Bullets.vue";
import type { IColumn, IRow } from "../../../../../metadata-utils/src/types";

const fetchTableDataMock = vi.fn();
const fetchTableMetadataMock = vi.fn();

vi.mock("../../../../app/composables/fetchTableData", () => ({
  default: (...args: unknown[]) => fetchTableDataMock(...args),
}));

vi.mock("../../../../app/composables/fetchTableMetadata", () => ({
  default: (...args: unknown[]) => fetchTableMetadataMock(...args),
}));

const nameColumn: IColumn = {
  id: "name",
  label: "Name",
  columnType: "STRING",
  key: 1,
};

const ageColumn: IColumn = {
  id: "age",
  label: "Age",
  columnType: "INT",
};

const refColumn: IColumn = {
  id: "owner",
  label: "Owner",
  columnType: "REF",
  refTableId: "Owner",
  refSchemaId: "test-schema",
  refLabelDefault: "${label}",
};

const columns: IColumn[] = [nameColumn, ageColumn];

function makeRows(count: number): IRow[] {
  return Array.from({ length: count }, (_, index) => ({
    name: `Bird ${index}`,
    age: index,
  }));
}

describe("Records.vue", () => {
  beforeEach(() => {
    clearNuxtData();
    fetchTableDataMock.mockReset();
    fetchTableMetadataMock.mockReset();
    fetchTableMetadataMock.mockResolvedValue({
      id: "pet",
      rowLabelTemplate: "${name}",
      columns,
    });
    fetchTableDataMock.mockResolvedValue({ rows: makeRows(3), count: 3 });
  });

  describe("layout dispatch", () => {
    it("calls fetchTableMetadata and fetchTableData with expandLevel 1, and renders TABLE by default", async () => {
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet" },
      });
      await flushPromises();

      expect(fetchTableMetadataMock).toHaveBeenCalledWith("test-schema", "pet");
      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "test-schema",
        "pet",
        expect.objectContaining({ expandLevel: 1 })
      );
      expect(wrapper.findAll("tbody tr").length).toBe(3);
    });

    it("orders every page by the key columns, so a page boundary never repeats or skips a row", async () => {
      const keyed: IColumn[] = [
        { ...nameColumn },
        { id: "ward", label: "Ward", columnType: "STRING", key: 1 },
        ageColumn,
      ];
      fetchTableMetadataMock.mockResolvedValue({ id: "pet", columns: keyed });
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(3), count: 25 });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 3 },
      });
      await flushPromises();

      wrapper.findComponent(Pagination).vm.$emit("update", 2);
      await flushPromises();

      const orders = fetchTableDataMock.mock.calls.map(
        ([, , options]) => options.orderby
      );
      expect(orders).toEqual([
        { name: "ASC", ward: "ASC" },
        { name: "ASC", ward: "ASC" },
      ]);
    });

    it("renders CARDS layout via the display prop", async () => {
      const display = "CARDS";
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", display },
      });
      await flushPromises();

      expect(wrapper.findComponent(RecordsCards).exists()).toBe(true);
    });

    it("renders LIST layout via the display prop, not RecordsCards", async () => {
      const display = "LIST";
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", display },
      });
      await flushPromises();

      expect(wrapper.findComponent(RecordsList).exists()).toBe(true);
      expect(wrapper.findComponent(RecordsCards).exists()).toBe(false);
    });

    it("renders LINKS layout via the display prop", async () => {
      const display = "LINKS";
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", display },
      });
      await flushPromises();

      expect(wrapper.findComponent(RecordsLinks).exists()).toBe(true);
    });

    it("renders BULLETS layout via the display prop, not RecordsLinks", async () => {
      const display = "BULLETS";
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", display },
      });
      await flushPromises();

      expect(wrapper.findComponent(RecordsBullets).exists()).toBe(true);
      expect(wrapper.findComponent(RecordsLinks).exists()).toBe(false);
    });

    it("takes title and detail columns from the displays of the fetched columns", async () => {
      fetchTableMetadataMock.mockResolvedValue({
        id: "pet",
        columns: [
          { ...nameColumn, display: "TITLE" },
          { ...ageColumn, display: "DETAIL" },
          {
            id: "secret",
            label: "Secret",
            columnType: "STRING",
            display: "HIDDEN",
          },
        ],
      });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet" },
      });
      await flushPromises();

      const headers = wrapper.findAll("th").map((th) => th.text());
      expect(headers).toEqual(["Name", "Age"]);
    });

    it("titles each row with the table's row label when no column is a TITLE and the caller passes no label", async () => {
      fetchTableMetadataMock.mockResolvedValue({
        id: "pet",
        label: "Pets",
        rowLabelTemplate: "${name} ${ward}",
        columns: [
          nameColumn,
          { id: "ward", label: "Ward", columnType: "STRING", key: 1 },
          { ...ageColumn, display: "DETAIL" },
        ],
      });
      fetchTableDataMock.mockResolvedValue({
        rows: [{ name: "Bird 0", ward: "north", age: 2 }],
        count: 1,
      });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet" },
      });
      await flushPromises();

      expect(wrapper.findAll("th").map((th) => th.text())).toEqual([
        "Pets",
        "Age",
      ]);
      expect(wrapper.get("tbody tr").text()).toContain("Bird 0 north");
    });

    it.each(["TABLE", "CARDS", "LIST", "LINKS", "BULLETS"] as const)(
      "shows the row label as the title in %s",
      async (display) => {
        fetchTableMetadataMock.mockResolvedValue({
          id: "pet",
          label: "Pets",
          rowLabelTemplate: "${name}!",
          columns: [nameColumn, { ...ageColumn, display: "DETAIL" }],
        });
        const wrapper = mount(Records, {
          props: { schemaId: "test-schema", tableId: "pet", display },
        });
        await flushPromises();

        expect(wrapper.text()).toContain("Bird 0!");
      }
    );

    it.each(["TABLE", "CARDS", "LIST", "LINKS", "BULLETS"] as const)(
      "in %s, a row with an empty TITLE value takes the row label, and can still be opened",
      async (display) => {
        fetchTableMetadataMock.mockResolvedValue({
          id: "pet",
          label: "Pets",
          rowLabelTemplate: "${name}",
          columns: [
            nameColumn,
            {
              id: "nick",
              label: "Nick",
              columnType: "STRING",
              display: "TITLE",
            },
          ],
        });
        fetchTableDataMock.mockResolvedValue({
          rows: [{ name: "Bird 0", nick: "Tweety" }, { name: "Bird 1" }],
          count: 2,
        });
        const wrapper = mount(Records, {
          props: {
            schemaId: "test-schema",
            tableId: "pet",
            display,
            rowClick: () => {},
          },
        });
        await flushPromises();

        expect(
          wrapper.findAll("button").map((button) => button.text())
        ).toEqual(["Tweety", "Bird 1"]);
      }
    );

    it("titles each row with the caller's label over the table's own, and with a TITLE column over both", async () => {
      const table = {
        id: "pet",
        label: "Pets",
        rowLabelTemplate: "${name}",
        columns,
      };
      fetchTableMetadataMock.mockResolvedValue(table);
      const title = { titleTemplate: "${name} (${age})", titleHeader: "Birds" };
      const labelled = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", ...title },
      });
      await flushPromises();

      expect(labelled.get("th").text()).toBe("Birds");
      expect(labelled.get("tbody tr").text()).toContain("Bird 0 (0)");

      clearNuxtData();
      fetchTableMetadataMock.mockResolvedValue({
        ...table,
        columns: [{ ...nameColumn, display: "TITLE" }, ageColumn],
      });
      const titled = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", ...title },
      });
      await flushPromises();

      expect(titled.get("th").text()).toBe("Name");
      expect(titled.get("tbody tr").text()).not.toContain("(0)");
    });

    it("hides empty details in LIST by default", async () => {
      fetchTableMetadataMock.mockResolvedValue({
        id: "pet",
        columns: [
          ...columns,
          { id: "color", label: "Color", columnType: "STRING" },
        ],
      });
      const wrapper = mount(Records, {
        props: {
          schemaId: "test-schema",
          tableId: "pet",
          display: "LIST",
        },
      });
      await flushPromises();

      expect(wrapper.find("dl").attributes("data-fold-columns")).toBe("2");
    });

    it("forwards showEmpty to the layout it renders", async () => {
      const wrapper = mount(Records, {
        props: {
          schemaId: "test-schema",
          tableId: "pet",
          display: "LIST",
          showEmpty: true,
        },
      });
      await flushPromises();

      const layout = wrapper.findComponent(RecordsList);
      expect(layout.props("showEmpty")).toBe(true);
    });

    it("shows a ref cell as its label, not an object", async () => {
      fetchTableMetadataMock.mockResolvedValue({
        id: "pet",
        columns: [
          { ...nameColumn, display: "TITLE" },
          { ...refColumn, display: "DETAIL" },
        ],
      });
      fetchTableDataMock.mockResolvedValue({
        rows: [{ name: "Tweety", owner: { label: "Morris" } }],
        count: 1,
      });

      const wrapper = mount(Records, {
        props: {
          schemaId: "test-schema",
          tableId: "pet",
        },
      });
      await flushPromises();

      expect(wrapper.find("tbody tr").text()).toContain("Morris");
    });
  });

  describe("paging", () => {
    it("re-queries fetchTableData when the page changes", async () => {
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(3), count: 9 });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 3 },
      });
      await flushPromises();
      fetchTableDataMock.mockClear();

      const nextControl = wrapper.findAll("nav a").at(-1)!;
      await nextControl.trigger("click");
      await flushPromises();

      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "test-schema",
        "pet",
        expect.objectContaining({ offset: 3, limit: 3 })
      );
    });

    it("re-queries with the new limit and resets to offset 0 when pageSize changes", async () => {
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(3), count: 9 });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 3 },
      });
      await flushPromises();
      fetchTableDataMock.mockClear();

      await wrapper.setProps({ pageSize: 5 });
      await flushPromises();

      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "test-schema",
        "pet",
        expect.objectContaining({ limit: 5, offset: 0 })
      );
    });

    it("resets to page 1 when filter changes the result set", async () => {
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(3), count: 9 });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 3 },
      });
      await flushPromises();
      const nextControl = wrapper.findAll("nav a").at(-1)!;
      await nextControl.trigger("click");
      await flushPromises();
      fetchTableDataMock.mockClear();

      await wrapper.setProps({ filter: { a: 2 } });
      await flushPromises();

      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "test-schema",
        "pet",
        expect.objectContaining({ offset: 0 })
      );
    });

    it("resets to page 1 when tableId changes the result set", async () => {
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(3), count: 9 });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 3 },
      });
      await flushPromises();
      const nextControl = wrapper.findAll("nav a").at(-1)!;
      await nextControl.trigger("click");
      await flushPromises();
      fetchTableDataMock.mockClear();

      await wrapper.setProps({ tableId: "other" });
      await flushPromises();

      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "test-schema",
        "other",
        expect.objectContaining({ offset: 0 })
      );
    });

    it("discards a stale metadata response so headers don't flip back after tableId changes", async () => {
      const weightColumn: IColumn = {
        id: "weight",
        label: "Weight",
        columnType: "INT",
      };
      let resolvePetMetadata: (value: {
        id: string;
        columns: IColumn[];
      }) => void;
      const petMetadata = new Promise<{ id: string; columns: IColumn[] }>(
        (resolve) => {
          resolvePetMetadata = resolve;
        }
      );
      fetchTableMetadataMock
        .mockReturnValueOnce(petMetadata)
        .mockResolvedValueOnce({
          id: "other",
          label: "Other",
          rowLabelTemplate: "${weight}",
          columns: [weightColumn],
        });
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(1), count: 1 });

      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet" },
      });
      await flushPromises();

      await wrapper.setProps({ tableId: "other" });
      await flushPromises();

      resolvePetMetadata!({ id: "pet", columns });
      await flushPromises();

      const headers = wrapper.findAll("th").map((th) => th.text());
      expect(headers).toEqual(["Other", "Weight"]);
    });

    it("discards a stale response when a newer request resolves later", async () => {
      let resolveFirst: (value: { rows: IRow[]; count: number }) => void;
      const firstResponse = new Promise<{ rows: IRow[]; count: number }>(
        (resolve) => {
          resolveFirst = resolve;
        }
      );
      fetchTableDataMock
        .mockReturnValueOnce(firstResponse)
        .mockResolvedValueOnce({
          rows: [{ name: "second", age: 1 }],
          count: 1,
        });

      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 3 },
      });
      await flushPromises();

      await wrapper.setProps({ filter: { a: 1 } });
      await flushPromises();

      resolveFirst!({ rows: [{ name: "first", age: 0 }], count: 1 });
      await flushPromises();

      expect(wrapper.find("tbody tr").text()).toContain("second");
    });

    it("renders the range and the total itself, including the empty and floor cases", async () => {
      fetchTableDataMock.mockResolvedValueOnce({
        rows: makeRows(3),
        count: 4,
      });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 3 },
      });
      await flushPromises();
      expect(wrapper.find("p").text()).toBe("1 - 3 of 4");
      wrapper.unmount();

      fetchTableDataMock.mockResolvedValueOnce({ rows: [], count: 0 });
      const empty = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 3 },
      });
      await flushPromises();
      expect(empty.find("p").exists()).toBe(false);
    });

    it("clamps the end of a last page that is not full, after the next control advances", async () => {
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(10), count: 57 });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", pageSize: 10 },
      });
      await flushPromises();

      fetchTableDataMock.mockResolvedValue({ rows: makeRows(7), count: 57 });
      const nextControl = wrapper.findAll("nav a").at(-1)!;
      for (let click = 0; click < 5; click++) {
        await nextControl.trigger("click");
        await flushPromises();
      }

      expect(wrapper.find("p").text()).toBe("51 - 57 of 57");
    });

    it.each([
      [3, 3, false],
      [0, 3, false],
      [4, 3, true],
    ])(
      "with %s rows at page size %s, shows the pager and the range text: %s",
      async (count, pageSize, shown) => {
        fetchTableDataMock.mockResolvedValue({
          rows: makeRows(Math.min(count, pageSize)),
          count,
        });
        const wrapper = mount(Records, {
          props: { schemaId: "test-schema", tableId: "pet", pageSize },
        });
        await flushPromises();

        expect(wrapper.findComponent(Pagination).exists()).toBe(shown);
        expect(wrapper.find("p").exists()).toBe(shown);
      }
    );

    it("adds no file under display/ or display/records/ named like a pagination component", () => {
      const displayDir = resolve(
        __dirname,
        "../../../../app/components/display"
      );
      const files = [
        ...readdirSync(displayDir),
        ...readdirSync(resolve(displayDir, "records")),
      ];
      const pagerFiles = files.filter((file) =>
        /pag(e|er|ination)/i.test(file)
      );
      expect(pagerFiles).toEqual([]);
    });

    it.each([
      ["TABLE", true],
      ["CARDS", true],
      ["LIST", true],
      ["LINKS", false],
      ["BULLETS", false],
    ] as const)(
      "renders Pagination for %s only when the layout pages (paginated: %s)",
      async (display, paginated) => {
        fetchTableDataMock.mockResolvedValue({ rows: makeRows(10), count: 25 });
        const wrapper = mount(Records, {
          props: { schemaId: "test-schema", tableId: "pet", display },
        });
        await flushPromises();

        expect(wrapper.findComponent(Pagination).exists()).toBe(paginated);
      }
    );
  });

  describe("load more (LINKS/BULLETS)", () => {
    it.each([
      ["LINKS", 50],
      ["BULLETS", 20],
    ] as const)(
      "requests %s's own batch size on the first fetch, not pageSize",
      async (display, batchSize) => {
        mount(Records, {
          props: {
            schemaId: "test-schema",
            tableId: "pet",
            pageSize: 3,
            display,
          },
        });
        await flushPromises();

        expect(fetchTableDataMock).toHaveBeenCalledWith(
          "test-schema",
          "pet",
          expect.objectContaining({ limit: batchSize, offset: 0 })
        );
      }
    );

    it("orders every load-more batch by the key columns, so a batch boundary never repeats or skips a row", async () => {
      fetchTableMetadataMock.mockResolvedValue({
        id: "pet",
        columns: [nameColumn, ageColumn],
      });
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(50), count: 130 });
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", display: "LINKS" },
      });
      await flushPromises();

      await wrapper.find("button").trigger("click");
      await flushPromises();

      const orders = fetchTableDataMock.mock.calls.map(
        ([, , options]) => options.orderby
      );
      expect(orders).toEqual([{ name: "ASC" }, { name: "ASC" }]);
    });

    it("shows remaining in the load-more control, advances offset on click, and drops the control at zero", async () => {
      const display = "LINKS";
      fetchTableDataMock
        .mockResolvedValueOnce({ rows: makeRows(50), count: 130 })
        .mockResolvedValueOnce({ rows: makeRows(50), count: 130 })
        .mockResolvedValueOnce({ rows: makeRows(30), count: 130 });

      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", display },
      });
      await flushPromises();

      const control = () => wrapper.find("button");
      expect(control().text()).toBe("Load more (80)");

      await control().trigger("click");
      await flushPromises();

      expect(fetchTableDataMock).toHaveBeenLastCalledWith(
        "test-schema",
        "pet",
        expect.objectContaining({ offset: 50, limit: 50 })
      );
      expect(control().text()).toBe("Load more (30)");

      await control().trigger("click");
      await flushPromises();

      expect(fetchTableDataMock).toHaveBeenLastCalledWith(
        "test-schema",
        "pet",
        expect.objectContaining({ offset: 100, limit: 50 })
      );
      expect(wrapper.find("button").exists()).toBe(false);
    });

    it("discards a stale load-more append when a filter change lands first", async () => {
      let resolveLoadMore: (value: { rows: IRow[]; count: number }) => void;
      const loadMoreResponse = new Promise<{ rows: IRow[]; count: number }>(
        (resolve) => {
          resolveLoadMore = resolve;
        }
      );
      fetchTableDataMock
        .mockResolvedValueOnce({ rows: makeRows(50), count: 130 })
        .mockReturnValueOnce(loadMoreResponse)
        .mockResolvedValueOnce({ rows: makeRows(1), count: 1 });

      const display = "LINKS";
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", display },
      });
      await flushPromises();

      await wrapper.find("button").trigger("click");
      await wrapper.setProps({ filter: { a: 1 } });
      await flushPromises();

      resolveLoadMore!({ rows: makeRows(50), count: 130 });
      await flushPromises();

      expect(wrapper.findComponent(RecordsLinks).props("rows")).toHaveLength(1);
    });

    it("renders no load-more control and no range line for LINKS while the fetch is still pending", () => {
      fetchTableDataMock.mockReturnValue(new Promise(() => {}));
      const display = "LINKS";
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet", display },
      });

      expect(wrapper.find("button").exists()).toBe(false);
      expect(wrapper.find("p.text-pagination").exists()).toBe(false);
    });

    it("refetches with the new layout's own batch size when the display prop changes, and with pageSize again when it changes back", async () => {
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(3), count: 3 });
      const wrapper = mount(Records, {
        props: {
          schemaId: "test-schema",
          tableId: "pet",
          pageSize: 3,
          display: "CARDS",
        },
      });
      await flushPromises();
      fetchTableDataMock.mockClear();

      await wrapper.setProps({ display: "LINKS" });
      await flushPromises();

      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "test-schema",
        "pet",
        expect.objectContaining({ limit: 50, offset: 0 })
      );
      fetchTableDataMock.mockClear();

      await wrapper.setProps({ display: "TABLE" });
      await flushPromises();

      expect(fetchTableDataMock).toHaveBeenCalledWith(
        "test-schema",
        "pet",
        expect.objectContaining({ limit: 3, offset: 0 })
      );
    });
  });

  describe("fetch failure", () => {
    it("shows an error message naming the table instead of an empty layout", async () => {
      fetchTableMetadataMock.mockRejectedValueOnce(new Error("boom"));
      const wrapper = mount(Records, {
        props: { schemaId: "test-schema", tableId: "pet" },
      });
      await flushPromises();

      expect(wrapper.text()).toContain("Could not load pet");
      expect(wrapper.find("table").exists()).toBe(false);
    });
  });

  describe("filter identity", () => {
    it("does not refetch or reset the page when a parent passes an equal but distinct filter object", async () => {
      fetchTableDataMock.mockResolvedValue({ rows: makeRows(3), count: 9 });
      const wrapper = mount(Records, {
        props: {
          schemaId: "test-schema",
          tableId: "pet",
          pageSize: 3,
          filter: { a: 1 },
        },
      });
      await flushPromises();
      const nextControl = wrapper.findAll("nav a").at(-1)!;
      await nextControl.trigger("click");
      await flushPromises();
      fetchTableDataMock.mockClear();

      await wrapper.setProps({ filter: { a: 1 } });
      await flushPromises();

      expect(fetchTableDataMock).not.toHaveBeenCalled();
      expect(wrapper.find("p").text()).toBe("4 - 6 of 9");
    });
  });
});
