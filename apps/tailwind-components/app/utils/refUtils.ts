import type { ColumnMetadata } from "../../../metadata-utils/src/types";

export function isRefLikeDetail(cellDetailColumn: ColumnMetadata) {
  const type = cellDetailColumn.columnType;
  return (
    type === "REF" ||
    type === "REF_ARRAY" ||
    type === "RADIO" ||
    type === "CHECKBOX" ||
    type === "SELECT" ||
    type === "ONTOLOGY" ||
    type === "ONTOLOGY_ARRAY" ||
    type === "MULTISELECT" ||
    type === "REFBACK"
  );
}
