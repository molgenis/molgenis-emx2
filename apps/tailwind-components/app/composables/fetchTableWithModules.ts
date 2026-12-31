import {
  hasModuleColumn,
  withModuleColumns,
} from "../../../metadata-utils/src/moduleColumns";
import type {
  ISchemaMetaData,
  ITableMetaData,
} from "../../../metadata-utils/src/types";
import fetchMetadata from "./fetchMetadata";

export default async (
  table: ITableMetaData
): Promise<{ table: ITableMetaData; schema?: ISchemaMetaData }> => {
  if (!hasModuleColumn(table)) {
    return { table };
  }
  const schema = await fetchMetadata(table.schemaId);
  return { schema, table: withModuleColumns(table, schema) };
};
