import { vi } from "vitest";
import type {
  IColumn,
  ISchemaMetaData,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";

export interface IBackendCall {
  schemaId: string;
  query: string;
  variables: Record<string, unknown>;
}

interface IRequest {
  body: { query: string; variables?: Record<string, unknown> };
}

export function tableOf(
  schemaId: string,
  id: string,
  columns: IColumn[]
): ITableMetaData {
  return {
    id,
    name: id,
    label: id,
    schemaId,
    tableType: "DATA",
    columns,
  };
}

export function schemaOf(
  id: string,
  ...tables: ITableMetaData[]
): ISchemaMetaData {
  return { id, label: id, tables };
}

function schemaIdOf(url: string): string {
  return url.split("/")[1] ?? "";
}

/** Stubs the network edge: metadata requests get their schema, data requests go to `answer`. */
export function stubBackend(
  schemas: ISchemaMetaData[],
  answer: (call: IBackendCall) => unknown
): IBackendCall[] {
  const calls: IBackendCall[] = [];
  const fetchStub = Object.assign(
    async (url: string) => {
      const schema = schemas.find(
        (candidate) => candidate.id === schemaIdOf(url)
      );
      if (!schema) {
        throw new Error(`no schema at ${url}`);
      }
      return { data: { _schema: schema } };
    },
    {
      raw: async (url: string, { body }: IRequest) => {
        const call = {
          schemaId: schemaIdOf(url),
          query: body.query.replace(/\s+/g, " "),
          variables: body.variables ?? {},
        };
        calls.push(call);
        return { _data: { data: answer(call) } };
      },
    }
  );
  vi.stubGlobal("$fetch", fetchStub);
  return calls;
}
