import axios from "axios";
import { enableAutoUnmount, flushPromises, mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import AggregateTable from "./AggregateTable.vue";

vi.mock("axios");

enableAutoUnmount(afterEach);

const columns = [
  { id: "category", columnType: "REF", refTableId: "Category" },
  { id: "tags", columnType: "ONTOLOGY_ARRAY", refTableId: "Tag" },
  { id: "weight", columnType: "DECIMAL" },
];

const keyColumn = { id: "name", columnType: "STRING", key: 1 };

function table(id: string, tableColumns: object[]) {
  return { id, name: id, columns: tableColumns };
}

let groupedQueries: string[] = [];

function serve(
  answer: () => Promise<any>,
  petColumns: object[] = [keyColumn, ...columns]
) {
  vi.mocked(axios.post).mockImplementation(async (_url, body: any) => {
    if (body.query.includes("_schema")) {
      return {
        data: {
          data: {
            _schema: {
              id: "pet store",
              tables: [
                table("Pet", petColumns),
                table("Category", [keyColumn]),
                table("Tag", [keyColumn]),
              ],
            },
          },
        },
      };
    }
    groupedQueries.push(body.query);
    return { data: { data: await answer() } };
  });
}

function refusal(message: string) {
  return () =>
    Promise.reject({
      message: "Request failed with status code 400",
      response: { data: { errors: [{ message }] } },
    });
}

let schemaNumber = 0;

async function showAggregate(graphqlFilter: object = {}, canView = true) {
  const wrapper = mount(AggregateTable, {
    props: {
      canView,
      schemaId: `pet store ${schemaNumber++}`,
      tableId: "Pet",
      allColumns: columns as any,
      graphqlFilter,
    },
  });
  await flushPromises();
  return wrapper;
}

function tableText(wrapper: Awaited<ReturnType<typeof showAggregate>>) {
  return wrapper
    .findAll("tbody")
    .at(-1)!
    .findAll("tr")
    .map((row) => row.text().replace(/\s+/g, " "));
}

beforeEach(() => {
  groupedQueries = [];
});

describe("the aggregate table", () => {
  test("shows the _count of each group", async () => {
    serve(async () => ({
      Pet_groupBy: [
        { _count: 3, category: { name: "cat" }, tags: { name: "red" } },
        { _count: 2, category: { name: "dog" } },
      ],
    }));

    const wrapper = await showAggregate();

    expect(groupedQueries[0]).toMatch(/Pet_groupBy\(filter: \$filter\)\s*{/);
    expect(groupedQueries[0]).toMatch(/\b_count\b/);
    expect(tableText(wrapper)).toEqual(["red3-", "not specified-2"]);
  });

  test("shows a sum, also when a group has no values", async () => {
    serve(async () => ({
      Pet_groupBy: [
        { _sum: { weight: 7.5 }, category: { name: "cat" } },
        { _sum: {}, category: { name: "dog" } },
      ],
    }));
    const wrapper = await showAggregate();

    await wrapper.get('input[type="radio"][value="sum"]').setValue();
    await flushPromises();

    expect(groupedQueries.at(-1)).toContain("_sum { weight }");
    expect(tableText(wrapper)).toEqual(["not specified7.5-"]);
  });

  test("offers a sum only to a user who can view the rows", async () => {
    serve(async () => ({
      Pet_groupBy: [{ _count: 3, tags: { name: "red" } }],
    }));

    const viewer = await showAggregate();
    const counter = await showAggregate({}, false);

    expect(viewer.findAll('input[type="radio"]')).toHaveLength(2);
    expect(counter.findAll('input[type="radio"]')).toHaveLength(0);
    expect(tableText(counter)).toEqual(["red3"]);
  });

  test.each([
    [
      "names the refused column of a filter",
      { name: { like: ["pooky"] } },
      "Filter 'name' is refused. This query needs VIEWER on table 'Pet'",
      "You do not have permission to filter on 'name'. Remove that filter to see the table.",
    ],
    [
      "names the refused link of a filter",
      { category: { name: { equals: "cat" } } },
      "Link 'category' needs VIEWER on table 'Category'",
      "You do not have permission to filter on 'category'. Remove that filter to see the table.",
    ],
    [
      "speaks of the filter when the server names no column",
      { category: { name: { equals: "cat" } } },
      "This query needs VIEWER on table 'Category'",
      "You do not have permission to filter on this data. Remove the filter to see the table.",
    ],
  ])("%s", async (_, filter, serverMessage, message) => {
    serve(refusal(serverMessage));

    const wrapper = await showAggregate(filter);

    expect(wrapper.get('[role="alert"]').text()).toBe(message);
  });

  test("shows the message of the server for another error", async () => {
    serve(refusal("Timed out"));

    const wrapper = await showAggregate({ name: { like: ["pooky"] } });

    expect(wrapper.get('[role="alert"]').text()).toBe("Timed out");
  });

  test("says when the table has no key, from the metadata", async () => {
    serve(async () => ({ Pet_groupBy: [] }), columns);

    const wrapper = await showAggregate();

    expect(wrapper.get('[role="alert"]').text()).toBe(
      "This table has no key, so its rows cannot be counted per group."
    );
    expect(groupedQueries).toEqual([]);
  });

  test("sorts rows and columns by label, with not specified last", async () => {
    serve(async () => ({
      Pet_groupBy: [
        { _count: 1 },
        { _count: 2, category: { name: "dog" }, tags: { name: "red" } },
        { _count: 3, category: { name: "cat" }, tags: { name: "blue" } },
      ],
    }));

    const wrapper = await showAggregate();

    expect(wrapper.findAll("thead th").map((head) => head.text())).toEqual([
      "",
      "cat",
      "dog",
      "not specified",
    ]);
    expect(tableText(wrapper)).toEqual([
      "blue3--",
      "red-2-",
      "not specified--1",
    ]);
  });

  test("shows an error when the metadata request fails", async () => {
    vi.mocked(axios.post).mockRejectedValue(new Error("Network Error"));

    const wrapper = await showAggregate();

    expect(wrapper.get('[role="alert"]').text()).toContain("Network Error");
    expect(wrapper.find(".aggregate-options").exists()).toBe(true);
  });
});
