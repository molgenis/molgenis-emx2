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

  it("opens the edit form of a subclass row with the fields of that subclass", async () => {
    const permissions = inheritanceDemoSchema.tables.map(({ id }) => ({
      id,
      canView: true,
      canUpdate: true,
    }));
    const listed = {
      ...listedRow,
      mg_tableclass: "InheritanceDemo.ClinicalResearchSubject",
    };
    const fetch = async (_: string, options?: { body?: unknown }) =>
      JSON.stringify(options?.body ?? "").includes("tablePermissions")
        ? { data: { _session: { tablePermissions: permissions } } }
        : { data: { _schema: inheritanceDemoSchema, _session: {} } };
    fetch.raw = async (_: string, options: { body: { query: string } }) => ({
      _data: {
        data: options.body.query.includes("ClinicalResearchSubject(")
          ? {
              ClinicalResearchSubject: [{ ...listed, trialEnrolment: "T1" }],
              ClinicalResearchSubject_agg: { count: 1 },
            }
          : { Subject: [listed], Subject_agg: { count: 1 } },
      },
    });
    vi.stubGlobal("$fetch", fetch);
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
        "input#InheritanceDemo-ClinicalResearchSubject-trialEnrolment-form-field-input"
      );
      expect(field?.value).toBe("T1");
    });
  });
});
