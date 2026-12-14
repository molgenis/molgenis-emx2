import type { IQueryMetaData } from "../../../metadata-utils/src/IQueryMetaData";
import type { ColumnMetadata, IRow } from "../../../metadata-utils/src/types";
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
    properties?.columns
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

  const response = await $fetch
    .raw(`/${schemaId}/graphql`, {
      method: "POST",
      body: {
        query,
        variables: { filter, orderby },
      },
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

  const data = response?._data.data ?? {};

  return { rows: data[tableId], count: data[`${tableId}_agg`].count };
};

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
  columnFilter: ColumnMetadata[] = [],
  rootLevel = true
) => {
  const metadata = await fetchMetadata(schemaId);

  const columns = columnFilter?.length
    ? columnFilter
    : metadata.tables.find((table) => table.id === tableId)?.columns || [];

  let gqlFields = "";
  for (const col of columns) {
    //we always expand the subfields of key, but other 'ref' fields only if they do not break server
    if (expandLevel > 0 || col.key) {
      if (
        !rootLevel &&
        [
          "REF_ARRAY",
          "REFBACK",
          "ONTOLOGY_ARRAY",
          "MULTISELECT",
          "CHECKBOX",
        ].includes(col.columnType)
      ) {
        //skip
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
