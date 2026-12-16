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
  it("lists the primary key columns, then the columns of the other keys", () => {
    const metadata = patientTable([
      { id: "name", key: 2, position: 1 },
      { id: "doctor", columnType: "REF", position: 2 },
      { id: "id", key: 1, position: 0 },
      { id: "birthDate", columnType: "DATE", key: 2, position: 3 },
    ]);

    expect(refListColumns(metadata).map((column) => column.id)).toEqual([
      "id",
      "name",
      "birthDate",
    ]);
  });

  it("skips system columns", () => {
    const metadata = patientTable([
      { id: "id", key: 1 },
      { id: "mg_draft", key: 2 },
    ]);

    expect(refListColumns(metadata).map((column) => column.id)).toEqual(["id"]);
  });

  it("is empty for a table without keys", () => {
    expect(refListColumns(patientTable([{ id: "name" }]))).toEqual([]);
  });
});
