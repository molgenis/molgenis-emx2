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

  test.each([
    ["true", 0],
    ["false", 1],
    ["age > 3", 2],
  ])("loaded required %s selects radio %i", async (required, index) => {
    const wrapper = mountModal({ required });
    await openModal(wrapper);

    const checked = radios(wrapper).map(
      (radio) => (radio.element as HTMLInputElement).checked
    );
    expect(checked).toEqual([0, 1, 2].map((i) => i === index));
  });

  test("a condition is sent as typed", async () => {
    const wrapper = mountModal({ required: "age > 3" });
    await openModal(wrapper);

    await wrapper.find("input#column_required").setValue("age > 5");

    expect(await applyAndRead(wrapper)).toBe("age > 5");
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

  test("picking the empty option sends null", async () => {
    const wrapper = mountModal({ key: 2 });
    await openModal(wrapper);

    await wrapper.find("select#column_key").setValue("");

    expect(await applyAndRead(wrapper, "key")).toBeNull();
  });
});
