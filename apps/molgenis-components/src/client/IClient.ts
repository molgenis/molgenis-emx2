import { Axios } from "axios";
import type {
  ISetting,
  ITableMetaData,
} from "../../../metadata-utils/src/types";
import type { IRow } from "../Interfaces/IRow";
import type { IQueryMetaData } from "../../../metadata-utils/src/IQueryMetaData";

export interface IClient {
  newClient: (schemaId?: string, externalAxios?: Axios) => INewClient;
}

export type AggFunction = "_count" | "_sum";

export interface INewClient {
  insertDataRow: (
    rowData: IRow,
    tableId: string,
    schemaId: string
  ) => Promise<any>;
  updateDataRow: (
    rowData: IRow,
    tableId: string,
    schemaId: string
  ) => Promise<any>;
  deleteRow: (rowKey: IRow, tableId: string) => Promise<any>;
  deleteAllTableData: (tableId: string) => Promise<any>;
  fetchSchemaMetaData: () => Promise<any>;
  fetchTableMetaData: (tableId: string) => Promise<ITableMetaData>;
  fetchCascadeDeleteMsg: (tableId: string) => Promise<string>;
  fetchTableData: (tableId: string, properties: IQueryMetaData) => Promise<any>;
  fetchTableDataValues: (
    tableId: string,
    properties: IQueryMetaData
  ) => Promise<any>;
  fetchRowData: (
    tableId: string,
    rowId: IRow,
    expandLevel?: number
  ) => Promise<any>;
  fetchAggregateData: (
    tableId: string,
    selectedColumn: { id: string; column: string },
    selectedRow: { id: string; column: string },
    filter: Object,
    aggFunction?: AggFunction,
    aggField?: string
  ) => Promise<any>;
  fetchSettings: () => Promise<any>;
  fetchSettingValue: (name: string) => Promise<any>;
  saveSetting: (key: string, value: any) => Promise<any>;
  saveTableSettings: (settings: ISetting[]) => Promise<any>;
  clearCache: () => void;
  convertRowToPrimaryKey: (
    row: IRow,
    tableId: string
  ) => Promise<Record<string, any>>;
  fetchOntologyOptions: (tableName: string) => Promise<any>;
  getPrimaryKeyFields: (schemaId: string, tableId: string) => Promise<string[]>;
}
