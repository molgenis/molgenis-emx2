import {
  isListDisplay,
  type ISchemaMetaData,
} from "../../../metadata-utils/src/types";
import fetchMetadata from "./fetchMetadata";

export default async function fetchListSchemas(
  schema: ISchemaMetaData,
  tableId: string
): Promise<ISchemaMetaData[]> {
  const table = schema.tables.find((candidate) => candidate.id === tableId);
  const schemaIds = new Set(
    (table?.columns ?? []).flatMap((column) =>
      isListDisplay(column.display) &&
      column.refSchemaId &&
      column.refSchemaId !== schema.id
        ? [column.refSchemaId]
        : []
    )
  );
  // A schema the visitor cannot read leaves its lists as plain values.
  const results = await Promise.allSettled(
    [...schemaIds].map((schemaId) => fetchMetadata(schemaId))
  );
  return results.flatMap((result) =>
    result.status === "fulfilled" ? [result.value] : []
  );
}
