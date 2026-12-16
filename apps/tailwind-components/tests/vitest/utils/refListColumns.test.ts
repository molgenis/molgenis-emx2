import { describe, expect, it } from "vitest";
import type {
  IColumn,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import { refListColumns } from "../../../app/utils/refListColumns";

function patientTable(columns: Partial<IColumn>[]): ITableMetaData {
  return {
    id: "Patient",
    schemaId: "hospital",
    name: "Patient",
    label: "Patient",
    tableType: "DATA",
    columns: columns.map((column) => ({
      columnType: "STRING",
      label: column.id,
      ...column,
    })) as IColumn[],
  } as ITableMetaData;
}

describe("refListColumns", () => {
  it("lists the first three columns in the order of the table", () => {
    const metadata = patientTable([
      { id: "id", key: 1 },
      { id: "name" },
      { id: "birthDate", columnType: "DATE" },
      { id: "doctor", columnType: "REF" },
    ]);

    expect(refListColumns(metadata).map((column) => column.id)).toEqual([
      "id",
      "name",
      "birthDate",
    ]);
  });

  it("skips system columns, headings, sections, files and refbacks", () => {
    const metadata = patientTable([
      { id: "mg_draft", columnType: "BOOL" },
      { id: "details", columnType: "SECTION" },
      { id: "id", key: 1 },
      { id: "personal", columnType: "HEADING" },
      { id: "photo", columnType: "FILE" },
      { id: "visits", columnType: "REFBACK" },
      { id: "name" },
    ]);

    expect(refListColumns(metadata).map((column) => column.id)).toEqual([
      "id",
      "name",
    ]);
  });
});
