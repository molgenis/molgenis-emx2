import { describe, it, expect } from "vitest";
import type { ColumnMetadata } from "../../../../metadata-utils/src/types";
import { computeDefaultFilters } from "../../../app/utils/filterUtils";

describe("computeDefaultFilters logic", () => {
  it("returns all ontology columns", () => {
    const columns: ColumnMetadata[] = [
      { id: "ont1", label: "Ont 1", columnType: "ONTOLOGY" },
      { id: "ont2", label: "Ont 2", columnType: "ONTOLOGY_ARRAY" },
      { id: "ont3", label: "Ont 3", columnType: "ONTOLOGY" },
      { id: "ont4", label: "Ont 4", columnType: "ONTOLOGY" },
      { id: "ont5", label: "Ont 5", columnType: "ONTOLOGY" },
      { id: "ont6", label: "Ont 6", columnType: "ONTOLOGY" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual(["ont1", "ont2", "ont3", "ont4", "ont5", "ont6"]);
  });

  it("returns RADIO, SELECT, ENUM and ENUM_ARRAY as default filters", () => {
    const columns: ColumnMetadata[] = [
      { id: "ont1", label: "Ont 1", columnType: "ONTOLOGY" },
      { id: "ont2", label: "Ont 2", columnType: "ONTOLOGY_ARRAY" },
      { id: "radio1", label: "Radio 1", columnType: "RADIO" },
      { id: "sel1", label: "Select 1", columnType: "SELECT" },
      { id: "enum1", label: "Enum 1", columnType: "ENUM" },
      { id: "enum2", label: "Enum 2", columnType: "ENUM_ARRAY" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual([
      "ont1",
      "ont2",
      "radio1",
      "sel1",
      "enum1",
      "enum2",
    ]);
  });

  it("excludes REF, REF_ARRAY, REFBACK, BOOL, CHECKBOX, MULTISELECT from defaults (regression guard)", () => {
    const columns: ColumnMetadata[] = [
      { id: "ref1", label: "Ref 1", columnType: "REF" },
      { id: "ref2", label: "Ref 2", columnType: "REF_ARRAY" },
      { id: "refback1", label: "Refback 1", columnType: "REFBACK" },
      { id: "bool1", label: "Bool 1", columnType: "BOOL" },
      { id: "cb1", label: "Checkbox 1", columnType: "CHECKBOX" },
      { id: "multi1", label: "Multi 1", columnType: "MULTISELECT" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual([]);
  });

  it("only ONTOLOGY/ONTOLOGY_ARRAY/RADIO/SELECT are auto-defaulted in a mixed list", () => {
    const columns: ColumnMetadata[] = [
      { id: "ont1", label: "Ont 1", columnType: "ONTOLOGY" },
      { id: "ont2", label: "Ont 2", columnType: "ONTOLOGY_ARRAY" },
      { id: "ref1", label: "Ref 1", columnType: "REF" },
      { id: "ref2", label: "Ref 2", columnType: "REF_ARRAY" },
      { id: "refback1", label: "Refback 1", columnType: "REFBACK" },
      { id: "bool1", label: "Bool 1", columnType: "BOOL" },
      { id: "cb1", label: "Checkbox 1", columnType: "CHECKBOX" },
      { id: "radio1", label: "Radio 1", columnType: "RADIO" },
      { id: "sel1", label: "Select 1", columnType: "SELECT" },
      { id: "multi1", label: "Multi 1", columnType: "MULTISELECT" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual(["ont1", "ont2", "radio1", "sel1"]);
  });

  it("excludes HEADING and SECTION columns", () => {
    const columns: ColumnMetadata[] = [
      { id: "heading1", label: "Heading", columnType: "HEADING" },
      { id: "section1", label: "Section", columnType: "SECTION" },
      { id: "ont1", label: "Ont 1", columnType: "ONTOLOGY" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual(["ont1"]);
  });

  it("excludes FILE columns", () => {
    const columns: ColumnMetadata[] = [
      { id: "file1", label: "File", columnType: "FILE" },
      { id: "ont1", label: "Ont 1", columnType: "ONTOLOGY" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual(["ont1"]);
  });

  it("excludes mg_* columns", () => {
    const columns: ColumnMetadata[] = [
      { id: "mg_internal", label: "Internal", columnType: "ONTOLOGY" },
      { id: "ont1", label: "Ont 1", columnType: "ONTOLOGY" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual(["ont1"]);
  });

  it("excludes STRING, INT, DATE and other non-default types", () => {
    const columns: ColumnMetadata[] = [
      { id: "str1", label: "String", columnType: "STRING" },
      { id: "int1", label: "Int", columnType: "INT" },
      { id: "date1", label: "Date", columnType: "DATE" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual([]);
  });

  it("excludes all string-like types (TEXT, EMAIL, HYPERLINK, UUID, AUTO_ID) and BOOL from mixed list", () => {
    const columns: ColumnMetadata[] = [
      { id: "text1", label: "Text", columnType: "TEXT" },
      { id: "email1", label: "Email", columnType: "EMAIL" },
      { id: "link1", label: "Link", columnType: "HYPERLINK" },
      { id: "uuid1", label: "UUID", columnType: "UUID" },
      { id: "auto1", label: "Auto ID", columnType: "AUTO_ID" },
      { id: "bool1", label: "Bool", columnType: "BOOL" },
      { id: "int1", label: "Int", columnType: "INT" },
    ];

    const result = computeDefaultFilters(columns);
    expect(result).toEqual([]);
  });
});
