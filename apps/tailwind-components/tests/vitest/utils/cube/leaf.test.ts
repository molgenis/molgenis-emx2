import { describe, expect, it } from "vitest";
import type { ColumnType } from "../../../../../metadata-utils/src/types";
import { columnTypeText } from "../../../../app/utils/cube/leaf";

describe("columnTypeText", () => {
  it.each<[ColumnType, string | undefined, string]>([
    ["ONTOLOGY", undefined, "ontology"],
    ["ONTOLOGY_ARRAY", undefined, "list of terms"],
    ["ENUM", undefined, "choice"],
    ["ENUM_ARRAY", undefined, "list of choices"],
    ["BOOL", undefined, "yes/no"],
    ["BOOL_ARRAY", undefined, "list of yes/no"],
    ["DATE", undefined, "year"],
    ["DATETIME", undefined, "year"],
    ["RADIO", "Sites", "choice from Sites"],
    ["CHECKBOX", "Labs", "list from Labs"],
    ["REF", "Sites", "link to Sites"],
    ["SELECT", "Sites", "link to Sites"],
    ["REF_ARRAY", "Sites", "links to Sites"],
    ["REFBACK", "Subpopulations", "links to Subpopulations"],
    ["MULTISELECT", "Sites", "links to Sites"],
  ])("says %s (%s) as %s", (columnType, refTableId, text) => {
    expect(columnTypeText(columnType, refTableId)).toBe(text);
  });
});
