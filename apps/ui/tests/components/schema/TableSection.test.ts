import { mount } from "@vue/test-utils";
import { describe, expect, test } from "vitest";
import TableSection from "../../../app/components/schema/TableSection.vue";
import type { IEditorTable } from "../../../app/util/schemaEditorUtils";

function patientTable(): IEditorTable {
  return {
    name: "Patient",
    oldName: "Patient",
    columns: [
      { name: "id", oldName: "id", table: "Patient", columnType: "STRING" },
      { name: "name", oldName: "name", table: "Patient", columnType: "STRING" },
      {
        name: "hospital",
        oldName: "hospital",
        table: "Patient",
        columnType: "REF",
        refTableName: "Hospital",
      },
    ],
  };
}

function mountSection(canEdit = true) {
  return mount(TableSection, {
    props: { table: patientTable(), schemaName: "hospitalSchema", canEdit },
  });
}

function columnRows(wrapper: ReturnType<typeof mountSection>) {
  return wrapper.findAll("table").at(-1)!.findAll("tbody tr");
}

describe("the columns of a table", () => {
  test("show the actions on top of the column name and the drag handle at the end", () => {
    const cells = columnRows(mountSection())[1]!.findAll("td");

    expect(
      cells[0]!.findAll("button").map((button) => button.attributes("id"))
    ).toEqual([
      "drop-column-Patient-1",
      "edit-column-Patient-1",
      "insert-column-Patient-1",
    ]);
    expect(cells[0]!.text()).toContain("name");
    expect(cells.at(-1)!.get("button").attributes("id")).toBe(
      "drag-column-Patient-1"
    );
  });

  test("move with the arrow keys on the drag handle", async () => {
    const wrapper = mountSection();

    await wrapper.get("#drag-column-Patient-1").trigger("keydown.up");
    await wrapper.get("#drag-column-Patient-1").trigger("keydown.down");
    await wrapper.get("#drag-column-Patient-0").trigger("keydown.up");

    expect(wrapper.emitted("moveColumn")).toEqual([
      [1, 0],
      [1, 2],
    ]);
  });

  test("have no actions or drag handle for someone who can not edit", () => {
    const wrapper = mountSection(false);

    expect(columnRows(wrapper)[0]!.findAll("button")).toHaveLength(0);
  });
});
