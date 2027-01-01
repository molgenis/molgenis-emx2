import type { IRow, ITableMetaData } from "../../../metadata-utils/src/types";
import type { ITablePermission } from "../../types/types";
import { parseMgTableclass } from "../utils/parseMgTableclass";
import {
  fetchSchemaPermissions,
  findTablePermission,
} from "../utils/schemaPermissions";
import fetchMetadata from "./fetchMetadata";
import fetchRowData from "./fetchRowData";

export interface ITypedRow {
  table: ITableMetaData;
  row: IRow;
}

export default async (
  listed: ITypedRow,
  rowId: IRow,
  neededPermission?: keyof Pick<ITablePermission, "canInsert" | "canUpdate">
): Promise<ITypedRow> => {
  const ownType = parseMgTableclass(listed.row.mg_tableclass);
  if (!ownType) {
    return listed;
  }
  const { schemaId, tableId: tableName } = ownType;
  try {
    const schema = await fetchMetadata(schemaId);
    const table = schema.tables.find(({ name }) => name === tableName);
    if (
      !table ||
      (table.id === listed.table.id && schemaId === listed.table.schemaId)
    ) {
      return listed;
    }
    if (neededPermission) {
      const { tablePermissions } = await fetchSchemaPermissions(schemaId);
      if (!findTablePermission(tablePermissions, table.id)?.[neededPermission])
        return listed;
    }
    return { table, row: await fetchRowData(schemaId, table.id, rowId) };
  } catch (error) {
    console.error(
      `Could not load "${tableName}" for this row, showing "${listed.table.id}" instead.`,
      error
    );
    return listed;
  }
};
