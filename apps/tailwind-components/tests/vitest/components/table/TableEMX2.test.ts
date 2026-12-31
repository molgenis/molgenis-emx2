import { mountSuspended } from "@nuxt/test-utils/runtime";
import { enableAutoUnmount, flushPromises } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import TableEMX2 from "../../../../app/components/table/TableEMX2.vue";
import { inheritanceDemoSchema } from "../../../../../metadata-utils/test/test-resources/inheritanceDemoSchema";

const listedRow = { subjectId: "s1", diagnoses: ["CockayneSyndrome"] };

function stubBackend() {
  const fetch = async (url: string) =>
    url === "/InheritanceDemo/graphql"
      ? { data: { _schema: inheritanceDemoSchema } }
      : { data: { _session: {} } };
  fetch.raw = async (_: string, options: { body: { query: string } }) => {
    const asksModules = options.body.query.includes("ageOfDiagnosis");
    const row = asksModules ? { ...listedRow, ageOfDiagnosis: 42 } : listedRow;
    return {
      _data: { data: { Subject: [row], Subject_agg: { count: 1 } } },
    };
  };
  vi.stubGlobal("$fetch", fetch);
}

enableAutoUnmount(afterEach);

describe("TableEMX2 with a table with modules", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    document.body.innerHTML = "";
  });

  it("opens the edit form with the stored module values of the row", async () => {
    stubBackend();
    const wrapper = await mountSuspended(TableEMX2, {
      attachTo: document.body,
      props: {
        schemaId: "InheritanceDemo",
        tableId: "Subject",
        canUpdate: true,
        enableFilters: false,
      },
    });
    await flushPromises();

    const edit = wrapper
      .findAll("button")
      .find((button) => button.text().trim() === "Edit for s1");
    await edit!.trigger("click");

    await vi.waitFor(() => {
      const field = document.querySelector<HTMLInputElement>(
        "input#InheritanceDemo-Subject-ageOfDiagnosis-form-field-input"
      );
      expect(field?.value).toBe("42");
    });
  });
});
