import type { ColumnMetadata } from "../../../../metadata-utils/src/types";

export const stringColumn: ColumnMetadata = {
  id: "name",
  label: "Name",
  columnType: "STRING",
};

export const intColumn: ColumnMetadata = {
  id: "age",
  label: "Age",
  columnType: "INT",
};

export const dateColumn: ColumnMetadata = {
  id: "birthdate",
  label: "Birth Date",
  columnType: "DATE",
};

export const boolColumn: ColumnMetadata = {
  id: "active",
  label: "Active",
  columnType: "BOOL",
};

export const refColumn: ColumnMetadata = {
  id: "pet",
  label: "Pet",
  columnType: "REF",
  refSchemaId: "test",
  refTableId: "Pet",
};

export const ontologyColumn: ColumnMetadata = {
  id: "disease",
  label: "Disease",
  columnType: "ONTOLOGY",
  refTableId: "Diseases",
  refSchemaId: "Ontologies",
};

export const ontologyArrayColumn: ColumnMetadata = {
  id: "tags",
  label: "Tags",
  columnType: "ONTOLOGY_ARRAY",
  refTableId: "Tag",
  refSchemaId: "Ontologies",
};

export function makeColumn(
  overrides: Partial<ColumnMetadata> & Pick<ColumnMetadata, "id" | "columnType">
): ColumnMetadata {
  return {
    label: overrides.id,
    ...overrides,
  };
}
