import { describe, expect, it } from "vitest";
import type {
  IColumn,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import { refListColumns } from "../../../app/utils/refListColumns";

const PATIENT = {
  id: "Patient",
  schemaId: "hospital",
  name: "Patient",
  label: "Patient",
  tableType: "DATA",
  columns: [
    { id: "id", label: "Id", columnType: "STRING", key: 1 },
    { id: "name", label: "Name", columnType: "STRING" },
    { id: "birthDate", label: "Birth date", columnType: "DATE" },
  ] as IColumn[],
} as ITableMetaData;

describe("refListColumns", () => {
  it("lists the configured columns in the configured order", () => {
    expect(
      refListColumns(PATIENT, ["birthDate", "name"]).map((column) => column.id)
    ).toEqual(["birthDate", "name"]);
  });

  it("skips a configured column the referenced table does not have", () => {
    expect(
      refListColumns(PATIENT, ["name", "doesNotExist"]).map(
        (column) => column.id
      )
    ).toEqual(["name"]);
  });

  it("is empty when nothing is configured", () => {
    expect(refListColumns(PATIENT)).toEqual([]);
  });
});
