import { mount } from "@vue/test-utils";
import { afterEach, describe, expect, it } from "vitest";
import { nextTick } from "vue";
import type { IColumn } from "../../../../../../metadata-utils/src/types";
import Columns from "../../../../../app/components/table/control/Columns.vue";

function column(id: string, position: number): IColumn {
  return { id, label: id, columnType: "STRING", position } as IColumn;
}

function mountColumns() {
  return mount(Columns, {
    props: {
      columns: [
        { column: column("name", 0), visible: true },
        { column: column("species", 1), visible: true },
      ],
    },
    attachTo: document.body,
  });
}

function speciesCheckbox(): HTMLInputElement {
  return document.querySelector<HTMLInputElement>(
    "#column-checkbox-group-species"
  )!;
}

function nameCheckbox(): HTMLInputElement {
  return document.querySelector<HTMLInputElement>(
    "#column-checkbox-group-name"
  )!;
}

function buttonNamed(name: string): HTMLButtonElement {
  return Array.from(
    document.querySelectorAll<HTMLButtonElement>("button")
  ).find((button) => button.textContent?.trim() === name)!;
}

async function open(wrapper: ReturnType<typeof mountColumns>) {
  wrapper.vm.open();
  await nextTick();
}

describe("table/control/Columns.vue", () => {
  afterEach(() => {
    document.body.innerHTML = "";
  });

  it("discards unsaved changes when the modal is closed without saving", async () => {
    const wrapper = mountColumns();
    await open(wrapper);
    speciesCheckbox().click();
    await nextTick();
    expect(speciesCheckbox().checked).toBe(false);

    window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    await nextTick();
    await open(wrapper);

    expect(speciesCheckbox().checked).toBe(true);
    expect(wrapper.emitted("update:columns")).toBeUndefined();
    wrapper.unmount();
  });

  it("selects all and deselects all columns before saving", async () => {
    const wrapper = mountColumns();
    await open(wrapper);

    buttonNamed("Deselect all").click();
    await nextTick();
    expect(nameCheckbox().checked).toBe(false);
    expect(speciesCheckbox().checked).toBe(false);

    buttonNamed("Select all").click();
    await nextTick();
    expect(nameCheckbox().checked).toBe(true);
    expect(speciesCheckbox().checked).toBe(true);
    wrapper.unmount();
  });
});
