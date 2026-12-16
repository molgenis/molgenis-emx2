import { mount } from "@vue/test-utils";
import { mountSuspended } from "@nuxt/test-utils/runtime";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useRouter } from "#imports";
import Table from "../../../../../app/components/display/records/Table.vue";
import ValueEMX2 from "../../../../../app/components/value/EMX2.vue";
import type { IColumn, IRow } from "../../../../../../metadata-utils/src/types";

const ageColumn: IColumn = {
  id: "age",
  label: "Age",
  columnType: "INT",
};

const rows: IRow[] = [
  { name: "Tweety", age: 3 },
  { name: "Sylvester", age: 5 },
];

describe("records/Table.vue", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("renders one table row per record, with the title in the first cell", () => {
    const wrapper = mount(Table, {
      props: {
        rows,
        titleTemplate: "${name}",
        titleLabel: "Name",
        columns: [ageColumn],
      },
    });

    const bodyRows = wrapper.find("tbody").findAll("tr");
    expect(bodyRows.length).toBe(2);
    expect(bodyRows[0].findAll("td")[0].find("div").text()).toBe("Tweety");
    expect(bodyRows[1].findAll("td")[0].find("div").text()).toBe("Sylvester");
  });

  it("renders columns as the remaining columns, through value/EMX2.vue", () => {
    const wrapper = mount(Table, {
      props: {
        rows,
        titleTemplate: "${name}",
        titleLabel: "Name",
        columns: [ageColumn],
      },
    });

    const bodyRows = wrapper.find("tbody").findAll("tr");
    const firstRowCells = bodyRows[0].findAll("td");
    expect(firstRowCells.length).toBe(2);
    expect(firstRowCells[1].find("div").text()).toBe("3");

    const ageCells = wrapper
      .findAllComponents(ValueEMX2)
      .filter((cell) => cell.props("metadata").id === "age");
    expect(ageCells.length).toBe(2);
    expect(ageCells[0]?.props("metadata")).toEqual(ageColumn);
    expect(ageCells[0]?.props("data")).toBe(3);
  });

  it("links the title to linkTo's route, navigating client-side", async () => {
    const push = vi.spyOn(useRouter(), "push").mockResolvedValue(undefined);
    const wrapper = await mountSuspended(Table, {
      props: {
        rows,
        titleTemplate: "${name}",
        titleLabel: "Name",
        columns: [ageColumn],
        linkTo: (row: IRow) => `/records/${row.name}`,
      },
    });

    const firstAnchor = wrapper.find("tbody tr td a");
    // runs after the link's own click handler, stops the test DOM from loading the page
    firstAnchor.element.addEventListener("click", (event) =>
      event.preventDefault()
    );
    await firstAnchor.trigger("click");

    expect(firstAnchor.attributes("href")).toBe("/records/Tweety");
    expect(firstAnchor.text()).toBe("Tweety");
    expect(firstAnchor.classes()).toContain("underline");
    expect(push.mock.calls.map(([to]) => to)).toEqual(["/records/Tweety"]);
  });

  it("renders no anchor when linkTo is not passed", () => {
    const wrapper = mount(Table, {
      props: {
        rows,
        titleTemplate: "${name}",
        titleLabel: "Name",
        columns: [ageColumn],
      },
    });

    expect(wrapper.find("tbody tr td a").exists()).toBe(false);
  });

  it("renders no title column when titleTemplate is not set", () => {
    const wrapper = mount(Table, {
      props: {
        rows,
        columns: [ageColumn],
        linkTo: (row: IRow) => `/records/${row.name}`,
      },
    });

    const headers = wrapper.find("thead").findAll("th");
    expect(headers.map((th) => th.text())).toEqual(["Age"]);
    const cells = wrapper.find("tbody tr").findAll("td");
    expect(cells.length).toBe(1);
    expect(cells[0]?.text()).toContain("Age");
    expect(wrapper.find("tbody tr td a").exists()).toBe(false);
  });

  it("repeats each column's label on its cell, for the stacked mobile layout", () => {
    const wrapper = mount(Table, {
      props: {
        rows,
        titleTemplate: "${name}",
        titleLabel: "Name",
        columns: [ageColumn],
      },
    });

    const firstDataRow = wrapper.find("tbody tr");
    const cells = firstDataRow.findAll("td");
    expect(cells[0]?.text()).toContain("Name");
    expect(cells[1].text()).toContain("Age");
  });
});
