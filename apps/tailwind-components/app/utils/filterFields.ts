import type { IColumn } from "../../../metadata-utils/src/types";
import fetchTableMetadata from "../composables/fetchTableMetadata";
import { mirrors, type IFieldNode } from "./dashboard/dimensionNodes";
import {
  isCountableType,
  isExcludedColumn,
  isRefExpandable,
  shouldExcludeSelfRef,
} from "./filterUtils";

export async function loadFilterFields(
  schemaId: string,
  tableId: string,
  rootColumns: IColumn[],
  trail: IColumn[]
): Promise<IFieldNode[]> {
  const here = trail.at(-1);
  const columns = here
    ? (
        await fetchTableMetadata(
          here.refSchemaId || schemaId,
          here.refTableId as string
        )
      ).columns
    : rootColumns;
  const parentTableId = here ? here.refTableId : tableId;
  const seen = [
    `${schemaId}/${tableId}`,
    ...trail.map(
      (column) => `${column.refSchemaId || schemaId}/${column.refTableId}`
    ),
  ];
  const nodes: IFieldNode[] = [];
  for (const column of columns ?? []) {
    if (isExcludedColumn(column)) continue;
    if (shouldExcludeSelfRef(column, parentTableId as string)) continue;
    if (here && mirrors(here, column)) continue;
    const path = [...trail, column];
    const dimension = {
      value: path.map((entry) => entry.id).join("."),
      path: path.map((entry) => entry.id),
      label: path.map((entry) => entry.label || entry.id).join(" › "),
      columns: path.map((entry) => ({
        ...entry,
        label: entry.label || entry.id,
      })),
    };
    if (isRefExpandable(column.columnType) && column.refTableId) {
      const target = `${column.refSchemaId || schemaId}/${column.refTableId}`;
      if (seen.includes(target)) continue;
      nodes.push({
        kind: "table",
        dimension,
        selectable: isCountableType(column.columnType),
      });
    } else {
      nodes.push({ kind: "column", dimension });
    }
  }
  return nodes;
}
