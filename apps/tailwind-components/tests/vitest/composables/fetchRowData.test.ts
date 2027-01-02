import { afterEach, describe, expect, it, vi } from "vitest";
import fetchRowData from "../../../app/composables/fetchRowData";
import { fetchNestedTableData } from "../../../app/composables/fetchTableData";
import { inheritanceDemoSchema } from "../../../../metadata-utils/test/test-resources/inheritanceDemoSchema";

function stubBackend(queries: string[], schema = inheritanceDemoSchema) {
  const metadata = async () => ({
    data: { _schema: schema },
  });
  metadata.raw = async (_: string, options: { body: { query: string } }) => {
    queries.push(options.body.query);
    return {
      _data: {
        data: { Subject: [{ subjectId: "s1" }], Subject_agg: { count: 1 } },
      },
    };
  };
  vi.stubGlobal("$fetch", metadata);
}

describe("fetching a row of a table with modules", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("asks for the module columns of the row", async () => {
    const queries: string[] = [];
    stubBackend(queries);

    await fetchRowData("InheritanceDemo", "Subject", { subjectId: "s1" });

    expect(queries[0]).toContain("neuroDegradationScore");
    expect(queries[0]).toContain("skinSeverity");
    expect(queries[0]).not.toContain("module-");
  });

  it("pages a list in a module column as a list", async () => {
    const queries: string[] = [];
    const schema = structuredClone(inheritanceDemoSchema);
    schema.tables
      .find((table) => table.id === "XerodermaPigmentosum")!
      .columns.push({
        id: "relatives",
        label: "relatives",
        columnType: "REF_ARRAY",
        refTableId: "Subject",
        refSchemaId: "NestedDemo",
        table: "XerodermaPigmentosum",
      });
    stubBackend(queries, schema);

    await fetchNestedTableData("NestedDemo", "Subject", {
      schemaId: "NestedDemo",
      tableId: "Subject",
      columnId: "relatives",
      filter: {},
    });

    expect(queries[0]).toContain("relatives(limit:20");
    expect(queries[0]).toContain("relatives_agg { count }");
  });
});
