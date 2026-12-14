import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import { ref } from "vue";
import Fields from "../../../../app/components/form/Fields.vue";
import type { UseForm } from "../../../../app/composables/useForm";
import type { ColumnMetadata } from "../../../../../metadata-utils/src/types";

function formWith(columns: ColumnMetadata[]) {
  return {
    visibleColumns: ref(columns),
    metadata: ref({ schemaId: "s", id: "t" }),
    onViewColumn: () => {},
    onLeaveViewColumn: () => {},
  } as unknown as UseForm;
}

describe("Fields.vue", () => {
  it("shows formLabel for sections and headings, falling back to label", () => {
    const columns: ColumnMetadata[] = [
      {
        id: "GeneralSection",
        label: "GeneralSection",
        formLabel: "General",
        columnType: "SECTION",
      },
      {
        id: "Variant1Header",
        label: "Variant1Header",
        formLabel: "Variant1",
        columnType: "HEADING",
      },
      { id: "plainHeader", label: "Plain header", columnType: "HEADING" },
    ];

    const wrapper = mount(Fields, {
      props: { form: formWith(columns) },
      global: { directives: { intersectionObserver: {} } },
    });

    expect(wrapper.findAll("h2").map((h) => h.text())).toEqual([
      "General",
      "Variant1",
      "Plain header",
    ]);
  });
});
