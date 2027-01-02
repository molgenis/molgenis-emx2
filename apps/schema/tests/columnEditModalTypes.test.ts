import { mount, VueWrapper } from "@vue/test-utils";
import { describe, expect, test } from "vitest";
import ColumnEditModal from "../src/components/ColumnEditModal.vue";

const table = { name: "Pet", columns: [] as Record<string, any>[] };

function mountModal(column: Record<string, any>) {
  return mount(ColumnEditModal, {
    props: {
      modelValue: {
        name: "name",
        table: "Pet",
        columnType: "STRING",
        ...column,
      },
      tableName: "Pet",
      columnIndex: 0,
      schema: { name: "pet store", tables: [table] },
      schemaNames: ["pet store"],
    },
  });
}

async function openModal(wrapper: VueWrapper) {
  await wrapper.find("button").trigger("click");
}

function radios(wrapper: VueWrapper) {
  return wrapper.findAll("input[id^=column_required_radio]");
}

async function applyAndRead(wrapper: VueWrapper, field = "required") {
  await wrapper
    .findAll("button")
    .filter((button) => button.text() === "Apply")[0]
    .trigger("click");
  return (wrapper.emitted("update:modelValue")![0][0] as Record<string, any>)[
    field
  ];
}

describe("required in the column editor", () => {
  test.each([
    [0, "true"],
    [1, "false"],
  ])("radio %i sends the text %s", async (index, expected) => {
    const wrapper = mountModal({
      required: expected === "true" ? "false" : "true",
    });
    await openModal(wrapper);

    await radios(wrapper)[index].setValue(true);

    expect(await applyAndRead(wrapper)).toBe(expected);
  });

  test("clearing the radio sends null, not the text null", async () => {
    const wrapper = mountModal({ required: "true" });
    await openModal(wrapper);

    await wrapper.find("button.radio-clear-value").trigger("click");

    expect(await applyAndRead(wrapper)).toBeNull();
  });
});

describe("key in the column editor", () => {
  test("picking key 2 sends the number 2", async () => {
    const wrapper = mountModal({});
    await openModal(wrapper);

    await wrapper.find("select#column_key").setValue("2");

    const emitted = await applyAndRead(wrapper, "key");
    expect(emitted).toBe(2);
  });
});
