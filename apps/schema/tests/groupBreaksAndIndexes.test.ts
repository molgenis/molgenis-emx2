import { mount, VueWrapper } from "@vue/test-utils";
import { describe, expect, test } from "vitest";
import SchemaView from "../src/components/SchemaView.vue";

const TABLE = 0;
const NAME_COLUMN = 1;
const WEIGHT_COLUMN = 2;

function mountSchemaEditor() {
  const columns = [
    { name: "name", columnType: "STRING", position: 1, key: 1 },
    { name: "weight", columnType: "DECIMAL", position: 2 },
  ].map((column) => ({ ...column, oldName: column.name, table: "Pet" }));
  return mount(SchemaView, {
    props: {
      modelValue: {
        name: "pet store",
        tables: [{ name: "Pet", oldName: "Pet", tableType: "DATA", columns }],
        ontologies: [],
      },
      schemaNames: ["pet store"],
      isManager: true,
      locales: ["en"],
    },
  });
}

async function edit(wrapper: VueWrapper, row: number) {
  await wrapper
    .findAll("button")
    .filter((button) => button.find("i.fa-pencil-alt").exists())
    [row].trigger("click");
}

async function apply(wrapper: VueWrapper) {
  await wrapper
    .findAll("button")
    .filter((button) => button.text() === "Apply")[0]
    .trigger("click");
}

function valueOf(wrapper: VueWrapper, selector: string) {
  return (wrapper.find(selector).element as HTMLInputElement).value;
}

describe("the settings for counts per group", () => {
  test("group breaks of a number column are kept after apply", async () => {
    const wrapper = mountSchemaEditor();

    await edit(wrapper, WEIGHT_COLUMN);
    await wrapper.find("input#column_group_breaks-0").setValue("60.5");
    await apply(wrapper);
    await edit(wrapper, WEIGHT_COLUMN);

    expect(valueOf(wrapper, "input#column_group_breaks-0")).toBe("60.5");
  });

  test("a text column has no group breaks", async () => {
    const wrapper = mountSchemaEditor();

    await edit(wrapper, NAME_COLUMN);

    expect(wrapper.find("input#column_name").exists()).toBe(true);
    expect(wrapper.find("input#column_group_breaks-0").exists()).toBe(false);
  });

  test("indexes of a table are kept after apply", async () => {
    const wrapper = mountSchemaEditor();

    await edit(wrapper, TABLE);
    await wrapper.find("input#table_indexes-0").setValue("weight,name");
    await apply(wrapper);
    await edit(wrapper, TABLE);

    expect(valueOf(wrapper, "input#table_indexes-0")).toBe("weight,name");
  });
});
