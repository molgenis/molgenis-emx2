import { getRowFilter } from "../utils/getRowFilter";
import type { columnValue, IRow } from "../../../metadata-utils/src/types";
import fetchTableData from "./fetchTableData";
import fetchTableMetadata from "./fetchTableMetadata";
import fetchTableWithModules from "./fetchTableWithModules";

export class RowNotFoundError extends Error {}

export default async (
  schemaId: string,
  tableId: string,
  rowId: IRow,
  expandLevel: number = 2
): Promise<Record<string, columnValue>> => {
  const metadata = await fetchTableMetadata(schemaId, tableId);
  const filter = getRowFilter(metadata.columns, rowId);

  const { table } = await fetchTableWithModules(metadata);

  const resp = await fetchTableData(schemaId, tableId, {
    columns: table.columns,
    filter,
    expandLevel,
    limit: 1,
    offset: 0,
  });

  if (resp.rows.length === 0) {
    throw new RowNotFoundError(
      `No data found for rowId ${rowId} in table ${tableId}`
    );
  }

  const row = resp.rows[0];
  return row ?? {};
};
