import { describe, expect, test, vi } from "vitest";
import type {
  ColumnType,
  IColumn,
  ISchemaMetaData,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import { deriveRecordQuery } from "../../../app/utils/deriveRecordQuery";

const served = new Map<string, ISchemaMetaData>();

vi.mock("../../../app/composables/fetchMetadata", () => ({
  default: async (schemaId: string) => {
    const schema = served.get(schemaId);
    if (!schema) throw new Error(`no access to ${schemaId}`);
    return schema;
  },
}));

function column(
  id: string,
  columnType: ColumnType,
  extra: Partial<IColumn> = {}
): IColumn {
  return { id, label: id, columnType, ...extra };
}

function ref(
  id: string,
  columnType: ColumnType,
  refTableId: string,
  extra: Partial<IColumn> = {}
): IColumn {
  return column(id, columnType, {
    refTableId,
    refSchemaId: "pets",
    ...extra,
  });
}

function table(id: string, columns: IColumn[]): ITableMetaData {
  return {
    id,
    name: id,
    label: id,
    schemaId: "pets",
    tableType: "DATA",
    columns,
  };
}

const schema: ISchemaMetaData = {
  id: "pets",
  label: "pets",
  tables: [
    table("Pet", [
      column("mg_insertedOn", "STRING"),
      column("about", "SECTION"),
      column("name", "STRING", { key: 1 }),
      column("photo", "FILE"),
      ref("owner", "REF", "Owner", { refLabel: "${name} ${city.name}" }),
      ref("category", "ONTOLOGY", "Categories", { refLabelDefault: "${name}" }),
      ref("plain", "REF", "Owner"),
      ref("sponsor", "REF", "Org", {
        refSchemaId: "other",
        refLabelDefault: "${name} ${country.code}",
      }),
      ref("toys", "REFBACK", "Toy", { refBackId: "pet" }),
      ref("friends", "REF_ARRAY", "Pet", { refLabelDefault: "${name}" }),
    ]),
    table("Owner", [
      column("name", "STRING", { key: 1 }),
      ref("city", "REF", "City"),
    ]),
    table("City", [
      column("name", "STRING", { key: 1 }),
      column("mg_draft", "BOOL"),
    ]),
    table("Toy", [
      column("name", "STRING", { key: 1 }),
      ref("pet", "REF", "Pet"),
      column("color", "STRING"),
      column("notes", "TEXT"),
      column("mg_draft", "BOOL"),
    ]),
  ],
};

function withColumns(
  patches: Record<string, Record<string, Partial<IColumn>>>
): ISchemaMetaData {
  return {
    ...schema,
    tables: schema.tables.map((candidate) => ({
      ...candidate,
      columns: candidate.columns.map((candidateColumn) => ({
        ...candidateColumn,
        ...patches[candidate.id]?.[candidateColumn.id],
      })),
    })),
  };
}

const other: ISchemaMetaData = {
  id: "other",
  label: "other",
  tables: [
    {
      ...table("Org", [
        column("code", "STRING", { key: 1 }),
        column("name", "STRING"),
        column("country", "REF", {
          refTableId: "Country",
          refSchemaId: "other",
        }),
      ]),
      schemaId: "other",
    },
    {
      ...table("Country", [column("code", "STRING", { key: 1 })]),
      schemaId: "other",
    },
  ],
};

async function query(
  patches: Parameters<typeof withColumns>[0] = {},
  others: ISchemaMetaData[] = [other]
) {
  served.clear();
  for (const each of [withColumns(patches), ...others]) {
    served.set(each.id, each);
  }
  return (await deriveRecordQuery("pets", "Pet")).replace(/\s+/g, " ");
}

describe("deriveRecordQuery", () => {
  test("asks one record by filter, with the table's own filter type", async () => {
    expect(await query()).toMatch(
      /^query \(\$filter: PetFilter\) \{ Pet\(filter: \$filter, limit: 1\) \{ .* \} \}$/
    );
  });

  test("selects no mg_ column and no section or heading, at the root or nested", async () => {
    const text = await query();
    expect(text).not.toContain("mg_");
    expect(text).not.toContain("about");
  });

  test("selects the file fragment for a file column", async () => {
    expect(await query()).toContain(
      "photo { id, size, filename, extension, url }"
    );
  });

  test("selects the paths an unconfigured ref's refLabel reads, nested ones included, plus its key", async () => {
    expect(await query()).toContain("owner { name city { name } }");
  });

  test("selects the refLabel paths of a ref whose display names a row part, not a list", async () => {
    expect(await query({ Pet: { owner: { display: "DETAIL" } } })).toContain(
      "owner { name city { name } }"
    );
  });

  test("selects only the key for a ref with no refLabel", async () => {
    expect(await query()).toContain("plain { name }");
  });

  test("selects name and label for an ontology column, whose table the schema metadata does not list", async () => {
    expect(await query()).toContain("category { name label }");
  });

  test("selects a ref into another schema from its refLabel paths, checked against that schema's own table", async () => {
    expect(await query()).toContain("sponsor { code name country { code } }");
  });

  test("drops JS words in the refLabel of a ref into another schema, as in its own schema", async () => {
    const text = await query({
      Pet: { sponsor: { refLabelDefault: "${name || 'untitled'}" } },
    });
    expect(text).toContain("sponsor { code name }");
    expect(text).not.toContain("untitled");
  });

  test("selects only the default label's paths of a ref into a schema the visitor cannot read", async () => {
    const text = await query(
      { Pet: { sponsor: { refLabel: "${name || 'untitled'}" } } },
      []
    );
    expect(text).toContain("sponsor { name country { code } }");
    expect(text).not.toContain("untitled");
  });

  test("selects one key row of a configured refback, as the record needs only to know it is not empty", async () => {
    const text = await query({ Pet: { toys: { display: "LIST" } } });
    expect(text).toContain("toys(limit: 1) { name }");
    expect(text).not.toContain("_agg");
  });

  test("selects all key fields of a configured ref array, without a limit", async () => {
    const text = await query({ Pet: { friends: { display: "LIST" } } });
    expect(text).toContain("friends { name }");
    expect(text).not.toContain("limit: 10");
  });

  test("selects no field of a listed table beyond its keys", async () => {
    const text = await query({
      Pet: { friends: { display: "LIST", refLabelDefault: "${name} ${age}" } },
    });
    expect(text).toContain("friends { name }");
    expect(text).not.toContain("age");
  });

  test("selects the key fields of a displayed ref into another schema", async () => {
    expect(await query({ Pet: { sponsor: { display: "LIST" } } })).toContain(
      "sponsor { code }"
    );
  });

  test("asks no limit and no count of an unconfigured refback", async () => {
    const text = await query();
    expect(text).toContain("toys { name }");
    expect(text).not.toContain("_agg");
  });
});
