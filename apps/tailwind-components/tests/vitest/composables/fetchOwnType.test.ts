import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { inheritanceDemoSchema } from "../../../../metadata-utils/test/test-resources/inheritanceDemoSchema";
import type { ISchemaMetaData } from "../../../../metadata-utils/src/types";
import fetchOwnType from "../../../app/composables/fetchOwnType";

const subject = inheritanceDemoSchema.tables.find(
  (table) => table.id === "Subject"
)!;
const clinicalResearchSubject = inheritanceDemoSchema.tables.find(
  (table) => table.id === "ClinicalResearchSubject"
)!;
const rowId = { subjectId: "s1" };
const ownRow = { subjectId: "s1", trialEnrolment: "T1" };

function otherSchema(id: string): ISchemaMetaData {
  const table = {
    ...clinicalResearchSubject,
    schemaId: id,
    id: "FarSubject",
    name: "Far Subject",
  };
  return { ...inheritanceDemoSchema, id, tables: [table] };
}

function stubBackend(schema: ISchemaMetaData, canUpdate: boolean) {
  const fetch = async (_: string, options: { body: unknown }) =>
    JSON.stringify(options.body).includes("tablePermissions")
      ? {
          data: {
            _session: {
              tablePermissions: schema.tables.map(({ id }) => ({
                id,
                name: id,
                canView: true,
                canUpdate,
              })),
            },
          },
        }
      : { data: { _schema: schema } };
  fetch.raw = async (_: string, options: { body: { query: string } }) => {
    const tableId = options.body.query.match(/query (\w+)/)![1]!;
    return {
      _data: { data: { [tableId]: [ownRow], [`${tableId}_agg`]: {} } },
    };
  };
  vi.stubGlobal("$fetch", fetch);
}

describe("the own type of a listed row", () => {
  beforeEach(() => {
    vi.spyOn(console, "error").mockImplementation(() => {});
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it("is the subclass of the row, with the values of that subclass", async () => {
    stubBackend(inheritanceDemoSchema, true);
    const row = {
      ...rowId,
      mg_tableclass: "InheritanceDemo.ClinicalResearchSubject",
    };

    const own = await fetchOwnType({ table: subject, row }, rowId);

    expect(own.table.id).toBe("ClinicalResearchSubject");
    expect(own.row).toEqual(ownRow);
  });

  it("is found by table name when that differs from the table id", async () => {
    stubBackend(otherSchema("OwnTypeByName"), true);
    const row = { ...rowId, mg_tableclass: "OwnTypeByName.Far Subject" };

    const own = await fetchOwnType({ table: subject, row }, rowId, "canUpdate");

    expect([own.table.schemaId, own.table.id]).toEqual([
      "OwnTypeByName",
      "FarSubject",
    ]);
  });

  it("is left alone when the user may not save there", async () => {
    stubBackend(otherSchema("OwnTypeReadOnly"), false);
    const row = { ...rowId, mg_tableclass: "OwnTypeReadOnly.Far Subject" };
    const listed = { table: subject, row };

    expect(await fetchOwnType(listed, rowId, "canUpdate")).toBe(listed);
    expect((await fetchOwnType(listed, rowId)).table.id).toBe("FarSubject");
  });

  it("is left alone when it cannot be read", async () => {
    vi.stubGlobal("$fetch", async () => {
      throw new Error("403");
    });
    const row = { ...rowId, mg_tableclass: "OwnTypeHidden.Far Subject" };
    const listed = { table: subject, row };

    expect(await fetchOwnType(listed, rowId)).toBe(listed);
  });
});
