import { describe, expect, test } from "vitest";
import type {
  ColumnType,
  IColumn,
  ISchemaMetaData,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import { deriveRecordQuery } from "../../../app/utils/deriveRecordQuery";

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

function query(patches: Parameters<typeof withColumns>[0] = {}) {
  return deriveRecordQuery(withColumns(patches), "Pet", []).replace(
    /\s+/g,
    " "
  );
}

describe("deriveRecordQuery", () => {
  test("asks one record by filter, with the table's own filter type", () => {
    expect(query()).toMatch(
      /^query \(\$filter: PetFilter\) \{ Pet\(filter: \$filter, limit: 1\) \{ .* \} \}$/
    );
  });

  test("selects no mg_ column and no section or heading, at the root or nested", () => {
    const text = query();
    expect(text).not.toContain("mg_");
    expect(text).not.toContain("about");
  });

  test("selects the file fragment for a file column", () => {
    expect(query()).toContain("photo { id, size, filename, extension, url }");
  });

  test("selects the paths an unconfigured ref's refLabel reads, nested ones included, plus its key", () => {
    expect(query()).toContain("owner { name city { name } }");
  });

  test("selects the refLabel paths of a ref whose display names a row part, not a list", () => {
    expect(query({ Pet: { owner: { display: "DETAIL" } } })).toContain(
      "owner { name city { name } }"
    );
  });

  test("selects only the key for a ref with no refLabel", () => {
    expect(query()).toContain("plain { name }");
  });

  test("selects name and label for an ontology column, whose table the schema metadata does not list", () => {
    expect(query()).toContain("category { name label }");
  });

  test("selects a ref into another schema from its refLabel paths alone, as that schema's metadata is not at hand", () => {
    expect(query()).toContain("sponsor { name country { code } }");
  });

  test("selects one key row of a configured refback, as the record needs only to know it is not empty", () => {
    const text = query({ Pet: { toys: { display: "LIST" } } });
    expect(text).toContain("toys(limit: 1) { name }");
    expect(text).not.toContain("_agg");
  });

  test("selects all key fields of a configured ref array, without a limit", () => {
    const text = query({ Pet: { friends: { display: "LIST" } } });
    expect(text).toContain("friends { name }");
    expect(text).not.toContain("limit: 10");
  });

  test("selects no field of a listed table beyond its keys", () => {
    const text = query({
      Pet: { friends: { display: "LIST", refLabelDefault: "${name} ${age}" } },
    });
    expect(text).toContain("friends { name }");
    expect(text).not.toContain("age");
  });

  test("selects a displayed ref into another schema from its refLabel paths alone, without needing its table", () => {
    expect(query({ Pet: { sponsor: { display: "LIST" } } })).toContain(
      "sponsor { name country { code } }"
    );
  });

  test("selects the key fields of a displayed ref into another schema when that schema's metadata is given", () => {
    const other: ISchemaMetaData = {
      id: "other",
      label: "other",
      tables: [
        {
          ...table("Org", [
            column("code", "STRING", { key: 1 }),
            column("name", "STRING"),
          ]),
          schemaId: "other",
        },
      ],
    };
    const text = deriveRecordQuery(
      withColumns({ Pet: { sponsor: { display: "LIST" } } }),
      "Pet",
      [other]
    ).replace(/\s+/g, " ");

    expect(text).toContain("sponsor { code }");
  });

  test("asks no limit and no count of an unconfigured refback", () => {
    const text = query();
    expect(text).toContain("toys { name }");
    expect(text).not.toContain("_agg");
  });
});
