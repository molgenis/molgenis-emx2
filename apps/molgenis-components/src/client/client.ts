import axios from "axios";
import type { AxiosError, AxiosResponse } from "axios";
import type {
  IColumn,
  ISchemaMetaData,
  ISetting,
  ITableMetaData,
} from "../../../metadata-utils/src/types";
import type { IRow } from "../Interfaces/IRow";
import type { ITablePermission } from "../components/account/Interfaces";
import { deepClone, getKeyValue } from "../components/utils";
import type { AggFunction } from "./IClient";
import type { IClient, INewClient } from "./IClient";
import type { IQueryMetaData } from "../../../metadata-utils/src/IQueryMetaData";
import { getColumnIds } from "./queryBuilder";
import { toFormData } from "../../../metadata-utils/src/toFormData";

// application wide cache for schema meta data
const schemaCache = new Map<string, Promise<ISchemaMetaData>>();

export {
  request,
  fetchSchemaMetaData,
  convertRowToPrimaryKey,
  fetchTablePermissions,
  resolveTablePermission,
};
const client: IClient = {
  newClient: (schemaId?: string): INewClient => {
    return {
      insertDataRow,
      updateDataRow,
      deleteRow: async (rowKey: IRow, tableId: string) => {
        return deleteRow(rowKey, tableId, schemaId);
      },
      deleteAllTableData: async (tableId: string) => {
        return deleteAllTableData(tableId, schemaId);
      },
      fetchSchemaMetaData: async () => {
        return fetchSchemaMetaData(schemaId);
      },
      fetchTableMetaData: async (tableId: string): Promise<ITableMetaData> => {
        const schema = await fetchSchemaMetaData(schemaId);
        return deepClone(schema).tables.find(
          (table: ITableMetaData) => table.id === tableId
        );
      },
      fetchCascadeDeleteMsg: async (tableId: string) => {
        const schema = await fetchSchemaMetaData(schemaId);
        function findReferingTables(
          tableId: string,
          found: Record<string, ITableMetaData>
        ) {
          const referringTables = schema.tables
            .filter((table) => table.id !== tableId && !found[table.id])
            .filter((table: ITableMetaData) => {
              return table.columns.find(
                (column: IColumn) =>
                  column.refTableId === tableId &&
                  (column.columnType === "REF" ||
                    column.columnType === "SELECT" ||
                    column.columnType === "RADIO") &&
                  column.cascadeDelete
              );
            });
          referringTables.forEach((table) => {
            found[table.id] = table;
            findReferingTables(table.id, found);
          });
        }
        const found: Record<string, ITableMetaData> = {};
        // recursively find tables that reference this table, passing the found tables so we don't get into an infinite loop
        findReferingTables(tableId, found);
        const cascadeTables = Object.values(found);

        return cascadeTables.length
          ? "Removing this row will also remove any rows in the following tables that reference this row: " +
              cascadeTables.map((table) => table.name).join(", ")
          : "";
      },
      fetchTableData: async (
        tableId: string,
        properties: IQueryMetaData = {}
      ) => {
        const schemaMetaData = await fetchSchemaMetaData(schemaId);
        return fetchTableData(tableId, properties, schemaMetaData);
      },
      fetchTableDataValues: async (
        tableId: string,
        properties: IQueryMetaData = {}
      ) => {
        const schemaMetaData = await fetchSchemaMetaData(schemaId);
        const dataResp = await fetchTableData(
          tableId,
          properties,
          schemaMetaData
        );
        return dataResp[tableId];
      },
      fetchRowData: async (
        tableId: string,
        rowId: IRow,
        expandLevel: number = 2
      ) => {
        const schemaMetaData = await fetchSchemaMetaData(schemaId);
        const tableMetaData = schemaMetaData.tables.find(
          (table: ITableMetaData) => table.id === tableId
        );
        const filter = tableMetaData?.columns
          ?.filter((column: IColumn) => column.key === 1)
          .reduce((accum: any, column: IColumn) => {
            accum[column.id] = { equals: rowId[column.id] };
            return accum;
          }, {});
        const resultArray = (
          await fetchTableData(
            tableId,
            {
              filter,
              expandLevel,
            },
            schemaMetaData
          )
        )[tableId];

        if (!resultArray.length || resultArray.length !== 1) {
          return undefined;
        } else {
          return resultArray[0];
        }
      },
      fetchAggregateData: async (
        tableId: string,
        selectedColumn: { id: string; column: string }, //should these be id?
        selectedRow: { id: string; column: string }, //should these be id?
        filter: Object,
        aggFunction?: AggFunction,
        aggField?: string
      ) => {
        const groupBy = `${tableId}_groupBy`;
        const aggregateQuery = `
        query ${groupBy}($filter: ${tableId}Filter){
          ${groupBy}(filter: $filter) {
            ${aggFunction} ${aggFunction === "_sum" ? `{ ${aggField} }` : ""},
            ${selectedColumn.id} {
              ${selectedColumn.column}
            },
            ${selectedRow.id} {
              ${selectedRow.column}
            }
          }
        }`;
        const data = await request(graphqlURL(schemaId), aggregateQuery, {
          filter,
        });
        return data?.[groupBy];
      },
      saveTableSettings: async (settings: ISetting[]) => {
        return request(
          graphqlURL(schemaId),
          `mutation change($settings:[MolgenisSettingsInput]){change(settings:$settings){message}}`,
          { settings }
        );
      },
      fetchSettings: async () => {
        return fetchSettings(schemaId);
      },
      fetchSettingValue: async (name: string) => {
        const settings = await fetchSettings(schemaId);
        const setting = settings.find(
          (setting: ISetting) => setting.key === name
        );
        if (setting) {
          return JSON.parse(setting.value);
        }
      },
      saveSetting: async (key: string, value: any) => {
        const createMutation = `mutation change($settings: [MolgenisSettingsInput]) {
            change(settings: $settings) {
              message
            }
          }`;

        const variables = {
          settings: {
            key: key,
            value: JSON.stringify(value),
          },
        };

        await request(graphqlURL(schemaId), createMutation, variables).catch(
          (e) => {
            console.error(e);
          }
        );
      },
      clearCache: () => {
        schemaCache.clear();
      },
      convertRowToPrimaryKey: async (row: IRow, tableId: string) => {
        return convertRowToPrimaryKey(row, tableId, schemaId);
      },
      fetchOntologyOptions: async (tableName: string) => {
        return fetchOntologyOptions(tableName, schemaId);
      },
      getPrimaryKeyFields,
    };
  },
};
export default client;

async function getPrimaryKeyFields(
  schemaId: string,
  tableId: string
): Promise<string[]> {
  return fetchSchemaMetaData(schemaId).then((schema) => {
    const table = schema.tables.find((table) => table.id === tableId);
    if (!table) {
      throw new Error(`Table ${tableId} not found in schema ${schemaId}`);
    }
    const keyFields = table.columns
      .filter((column) => column.key === 1)
      .map((column) => column.id);
    return keyFields;
  });
}

const metadataQuery = `{
  _schema {
    id,
    tables {
      id,
      name,
      label, 
      description,
      tableType,
      semantics,
      columns {
        id,
        name,
        label,
        formLabel,
        description,
        columnType,
        key,
        refTableId,
        refSchemaId,
        cascadeDelete,
        refLinkId,
        refLabel,
        refLabelDefault,
        refBackId,
        required,
        defaultValue,
        readonly,
        semantics,
        position,
        computed,
        visible,
        validation
      }
      settings { 
        key,
        value 
      }
    }
  }
}`;

const graphqlURL = (schemaId?: string) => {
  return schemaId ? "/" + schemaId + "/graphql" : "graphql";
};

const insertDataRow = (rowData: IRow, tableId: string, schemaId: string) => {
  const formData = toFormData(rowData);
  const query = `mutation insert($value:[${tableId}Input]){insert(${tableId}:$value){message}}`;
  formData.append("query", query);
  return axios.post(graphqlURL(schemaId), formData);
};

const updateDataRow = (rowData: IRow, tableId: string, schemaId: string) => {
  const formData = toFormData(rowData);
  const query = `mutation update($value:[${tableId}Input]){update(${tableId}:$value){message}}`;
  formData.append("query", query);
  return axios.post(graphqlURL(schemaId), formData);
};

const deleteRow = async (row: IRow, tableId: string, schemaId?: string) => {
  const query = `mutation delete($pkey:[${tableId}Input]){delete(${tableId}:$pkey){message}}`;
  const key = await convertRowToPrimaryKey(row, tableId, schemaId);
  const variables = { pkey: [key] };
  return axios.post(graphqlURL(schemaId), { query, variables });
};

const deleteAllTableData = (tableId: string, schemaId?: string) => {
  const query = `mutation {truncate(tables:"${tableId}" async:true){taskId message}}`;
  return axios.post(graphqlURL(schemaId), { query });
};

const fetchSchemaMetaData = async (
  schemaId?: string
): Promise<ISchemaMetaData> => {
  const currentschemaId = schemaId ? schemaId : "CACHE_OF_CURRENT_SCHEMA";
  if (schemaCache.has(currentschemaId)) {
    return schemaCache.get(currentschemaId) as Promise<ISchemaMetaData>;
  }

  const promise = axios
    .post(graphqlURL(schemaId), { query: metadataQuery })
    .then((result: AxiosResponse<{ data: { _schema: ISchemaMetaData } }>) => {
      const schema = result.data.data._schema;
      return deepClone(schema);
    })
    .catch((error: AxiosError) => {
      console.log(error);
      schemaCache.delete(currentschemaId);
      throw error;
    });

  schemaCache.set(currentschemaId, promise);
  return promise;
};

const fetchTableData = async (
  tableId: string,
  properties: IQueryMetaData,
  metadata: ISchemaMetaData
) => {
  const limit = properties.limit ? properties.limit : 20;
  const offset = properties.offset ? properties.offset : 0;
  const expandLevel = properties.expandLevel ?? 2;
  const search = properties.searchTerms
    ? ',search:"' + properties.searchTerms.trim() + '"'
    : "";

  const schemaId = metadata.id;
  const columnIds = await getColumnIds(schemaId, tableId, expandLevel);
  const tableDataQuery = `query ${tableId}( $filter:${tableId}Filter, $orderby:[${tableId}orderby] ) {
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

  const filter = properties.filter ? properties.filter : {};
  const orderby = properties.orderby ? [properties.orderby] : [];
  const resp = await axios
    .post(graphqlURL(schemaId), {
      query: tableDataQuery,
      variables: { filter, orderby },
    })
    .catch((error: AxiosError) => {
      console.log(error);
      throw error;
    });
  return resp?.data.data;
};

const fetchOntologyOptions = async (
  tableId: string,
  schemaId: string | undefined
) => {
  const tableDataQuery = `query ${tableId} {
        ${tableId}(
          limit:100000
          orderby: { order: ASC }
          )
          {
          	order 
            name 
            label 
            parent { order name label } 
            children { order name label parent { name } } 
          }
        }`;
  const resp = await axios
    .post(graphqlURL(schemaId), {
      query: tableDataQuery,
    })
    .catch((error: AxiosError) => {
      console.log(error);
      throw error;
    });
  return resp?.data.data[tableId];
};

const fetchSettings = async (schemaId?: string) => {
  return (await request(graphqlURL(schemaId), "{_settings{key, value}}"))
    ._settings;
};

// session scoped cache of table permissions per schema, so a form referencing
// another schema can resolve insert/update/delete rights without refetching
const tablePermissionsCache = new Map<string, Promise<ITablePermission[]>>();

const fetchTablePermissions = (
  schemaId: string
): Promise<ITablePermission[]> => {
  if (!tablePermissionsCache.has(schemaId)) {
    tablePermissionsCache.set(
      schemaId,
      request(
        graphqlURL(schemaId),
        "{_session{tablePermissions{id,name,canView,canInsert,canUpdate,canDelete,isRowLevel}}}"
      ).then((response) => response?._session?.tablePermissions ?? [])
    );
  }
  return tablePermissionsCache.get(schemaId)!;
};

// resolve the permission of a referenced table: same-schema references are
// already in the seed (the current session), a reference to another schema is
// fetched (and cached) from that schema
const resolveTablePermission = async (
  schemaId: string,
  tableId: string,
  seed: ITablePermission[] = []
): Promise<ITablePermission | undefined> => {
  const match = (p: ITablePermission) => p.id === tableId || p.name === tableId;
  return (
    seed.find(match) ??
    (schemaId ? (await fetchTablePermissions(schemaId)).find(match) : undefined)
  );
};

const request = async (url: string, graphql: string, variables?: any) => {
  const data: { query: string; variables?: any } = { query: graphql };
  if (variables) {
    data.variables = variables;
  }
  return axios
    .post(url, data)
    .then((result: AxiosResponse) => {
      return result?.data?.data;
    })
    .catch((error: AxiosError<any>): string => {
      const detailedErrorMessage = error.response?.data?.errors
        ?.map((error: { message: string }) => {
          return error.message;
        })
        .join(". ");
      throw detailedErrorMessage || error.message;
    });
};

async function convertRowToPrimaryKey(
  row: IRow,
  tableId: string,
  schemaId?: string
): Promise<Record<string, any>> {
  const schema = await fetchSchemaMetaData(schemaId);
  const tableMetadata = schema.tables.find(
    (table: ITableMetaData) => table.id === tableId
  );
  if (!tableMetadata?.columns) {
    throw new Error("Empty columns in metadata");
  } else {
    return await tableMetadata.columns.reduce(
      async (accumPromise: Promise<IRow>, column: IColumn): Promise<IRow> => {
        let accum: IRow = await accumPromise;
        const cellValue = row[column.id];
        if (column.key === 1 && (cellValue || cellValue === 0)) {
          accum[column.id] = await getKeyValue(
            cellValue,
            column,
            column.refSchemaId || schema.id
          );
        }
        return accum;
      },
      Promise.resolve({})
    );
  }
}
