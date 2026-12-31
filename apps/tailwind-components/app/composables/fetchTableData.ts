import { withModuleColumns } from "../../../metadata-utils/src/moduleColumns";
import type { IQueryMetaData } from "../../../metadata-utils/src/IQueryMetaData";
import {
  isListDisplay,
  type IColumn,
  type IRow,
} from "../../../metadata-utils/src/types";
import type { IRecordThrough } from "../../types/recordConfig";
import { createError } from "nuxt/app";
import { FetchError } from "ofetch";
import {
  DATA_NOT_FOUND_ERROR,
  MISSING_REFERENCE_PERMISSION_ERROR,
} from "../utils/constants";
import { fetchErrorToNuxtError } from "../utils/fetchErrorToNuxtError";
import fetchMetadata from "./fetchMetadata";

export interface ITableDataResponse {
  rows: IRow[];
  count: number;
}

export default async (
  schemaId: string,
  tableId: string,
  properties?: IQueryMetaData
): Promise<ITableDataResponse> => {
  const limit = properties?.limit ? properties?.limit : 20;
  const offset = properties?.offset ? properties?.offset : 0;
  const expandLevel =
    properties?.expandLevel || properties?.expandLevel == 0
      ? properties?.expandLevel
      : 2;
  const search = properties?.searchTerms
    ? ',search:"' + properties?.searchTerms.trim() + '"'
    : "";

  const columnIds: string = await getColumnIds(
    schemaId,
    tableId,
    expandLevel,
    properties?.columns,
    true,
    properties?.listCounts
  );
  const query = `query ${tableId}( $filter:${tableId}Filter, $orderby:[${tableId}orderby] ) {
        ${tableId}(
          filter:$filter,
          limit:${limit}, 
          offset:${offset}${search},
          orderby:$orderby
          )
          {
            ${columnIds}
          }
          ${tableId}_agg( filter:$filter${search} ) {
            count
          }
        }`;

  const filter = properties?.filter ? properties?.filter : {};
  const orderby = properties?.orderby ? [properties?.orderby] : [];

  const data = await post(schemaId, tableId, query, { filter, orderby });

  return { rows: data[tableId], count: data[`${tableId}_agg`].count };
};

const LIST_COLUMN_TYPES = [
  "REF_ARRAY",
  "REFBACK",
  "ONTOLOGY_ARRAY",
  "MULTISELECT",
  "CHECKBOX",
];

export async function fetchNestedTableData(
  schemaId: string,
  tableId: string,
  through: IRecordThrough,
  properties?: IQueryMetaData
): Promise<ITableDataResponse> {
  const { columnId } = through;
  const parentMetadata = await fetchMetadata(through.schemaId);
  const parentTable = parentMetadata.tables.find(
    (table) => table.id === through.tableId
  );
  const column =
    parentTable &&
    withModuleColumns(parentTable, parentMetadata).columns.find(
      (candidate) => candidate.id === columnId
    );
  const isList = !!column && LIST_COLUMN_TYPES.includes(column.columnType);
  const columnIds = await getColumnIds(
    schemaId,
    tableId,
    properties?.expandLevel ?? 2
  );
  const limit = properties?.limit || 20;
  const offset = properties?.offset || 0;
  const order = Object.entries(properties?.orderby ?? {})
    .map(([column, direction]) => `${column}:${direction}`)
    .join(", ");
  const paging = `limit:${limit}, offset:${offset}${
    order ? `, orderby:{${order}}` : ""
  }`;
  const field = isList
    ? `${columnId}(${paging}) { ${columnIds} } ${columnId}_agg { count }`
    : `${columnId} { ${columnIds} }`;
  const query = `query ${through.tableId}( $filter:${through.tableId}Filter ) {
        ${through.tableId}( filter:$filter ) { ${field} }
      }`;

  const data = await post(through.schemaId, through.tableId, query, {
    filter: through.filter,
  });

  const parent = data[through.tableId]?.[0];
  if (isList) {
    return {
      rows: parent?.[columnId] ?? [],
      count: parent?.[`${columnId}_agg`]?.count ?? 0,
    };
  }
  const rows = parent?.[columnId] ? [parent[columnId]] : [];
  return { rows, count: rows.length };
}

async function post(
  schemaId: string,
  tableId: string,
  query: string,
  variables: Record<string, unknown>
) {
  const response = await $fetch
    .raw(`/${schemaId}/graphql`, {
      method: "POST",
      body: { query, variables },
    })
    .catch((error) => {
      if (isMissingReferencePermissionError(error)) {
        console.error(MISSING_REFERENCE_PERMISSION_ERROR, error);
        throw createError({
          status: error instanceof FetchError ? error.statusCode ?? 500 : 500,
          message: MISSING_REFERENCE_PERMISSION_ERROR,
          cause: error,
        });
      }
      const message = `Could not fetch data for table: ${tableId} in schema: ${schemaId}. ${DATA_NOT_FOUND_ERROR}`;
      console.error(message, error);
      throw fetchErrorToNuxtError(error, message);
    });
  return response?._data.data ?? {};
}

function isMissingReferencePermissionError(error: any): boolean {
  const responseBody =
    error?.response?._data ?? error?.data ?? error?.response?.body;
  return !!responseBody?.errors?.[0]?.message?.includes("FieldUndefined");
}

export const getColumnIds = async (
  schemaId: string,
  tableId: string,
  //allows expansion of ref fields to add their next layer of details.
  expandLevel: number,
  columnFilter: IColumn[] = [],
  rootLevel = true,
  listCounts = false
) => {
  const metadata = await fetchMetadata(schemaId);

  const columns = columnFilter?.length
    ? columnFilter
    : metadata.tables.find((table) => table.id === tableId)?.columns || [];

  let gqlFields = "";
  for (const col of columns) {
    //we always expand the subfields of key, but other 'ref' fields only if they do not break server
    if (expandLevel > 0 || col.key) {
      if (!rootLevel && LIST_COLUMN_TYPES.includes(col.columnType)) {
        //skip
      } else if (listCounts && isCountedList(col)) {
        gqlFields += ` ${col.id}_agg { count }`;
      } else if (
        [
          "REF",
          "REF_ARRAY",
          "REFBACK",
          "MULTISELECT",
          "CHECKBOX",
          "SELECT",
          "RADIO",
        ].includes(col.columnType)
      ) {
        gqlFields =
          gqlFields +
          " " +
          col.id +
          " {" +
          (await getColumnIds(
            col.refSchemaId || schemaId,
            col.refTableId || tableId,
            //indicate that sub queries should not be expanded on ref_array, refback, ontology_array
            expandLevel - 1,
            [],
            false
          )) +
          " }";
      } else if (["ONTOLOGY", "ONTOLOGY_ARRAY"].includes(col.columnType)) {
        gqlFields = gqlFields + " " + col.id + " {name, label}";
      } else if (col.columnType === "FILE") {
        gqlFields += ` ${col.id} { id, size, filename, extension, url }`;
      } else if (!["HEADING", "SECTION"].includes(col.columnType)) {
        gqlFields += ` ${col.id}`;
      }
    }
  }

  return gqlFields;
};

function isCountedList(column: IColumn): boolean {
  return (
    isListDisplay(column.display) &&
    (column.columnType === "REF_ARRAY" || column.columnType === "REFBACK")
  );
}
