import type {
  ColumnType,
  IColumn,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import { leafKind } from "./leaf";
import fetchGraphql from "../../composables/fetchGraphql";
import fetchTableMetadata from "../../composables/fetchTableMetadata";

interface IDimensionNodeBase {
  id: string;
  label: string;
  columnType: ColumnType;
  description?: string;
  refTableId?: string;
}

export interface IDimensionLeaf extends IDimensionNodeBase {
  kind: "dimension";
  keyIds?: string[];
  hasName?: boolean;
}

export interface INavigationNode extends IDimensionNodeBase {
  kind: "navigation";
  refSchemaId: string;
  refTableId: string;
  cubeTypeName: string;
  children: IDimensionNode[] | null;
  error?: string;
}

export type IDimensionNode = IDimensionLeaf | INavigationNode;

export type CubeFields = Record<string, string>;

const NAVIGATION_TYPES = new Set<ColumnType>([
  "REF",
  "REF_ARRAY",
  "REFBACK",
  "SELECT",
  "MULTISELECT",
]);
function parseCubeFields(introspection: {
  __type: { fields: { name: string; type: { name: string } }[] } | null;
}): CubeFields {
  return Object.fromEntries(
    (introspection.__type?.fields ?? []).map((field) => [
      field.name,
      field.type.name,
    ])
  );
}

async function toDimensionNodes(
  schemaId: string,
  table: ITableMetaData,
  cubeFields: CubeFields
): Promise<IDimensionNode[]> {
  const nodes = await Promise.all(
    table.columns.map(async (column) => {
      const cubeTypeName = cubeFields[column.id];
      const node = toNode(column, cubeTypeName);
      return cubeTypeName &&
        node?.kind === "dimension" &&
        KEYED_TYPES.has(column.columnType)
        ? { ...node, ...(await keysOf(schemaId, column, cubeTypeName)) }
        : node;
    })
  );
  return nodes.filter((node) => node !== undefined);
}

const KEYED_TYPES = new Set<ColumnType>(["RADIO", "CHECKBOX"]);
const STRING_KEY_TYPES = new Set<ColumnType>([
  "STRING",
  "TEXT",
  "EMAIL",
  "HYPERLINK",
  "AUTO_ID",
]);

async function keysOf(
  schemaId: string,
  column: IColumn,
  cubeTypeName: string
): Promise<Pick<IDimensionLeaf, "keyIds" | "hasName">> {
  if (!column.refSchemaId || !column.refTableId) return {};
  const [target, cubeFields] = await Promise.all([
    fetchTableMetadata(column.refSchemaId, column.refTableId),
    fetchCubeFields(schemaId, cubeTypeName),
  ]);
  const keys = target.columns
    .filter((entry) => entry.key === 1)
    .sort((a, b) => (a.position ?? 0) - (b.position ?? 0));
  const keyIds = keys.map((entry) => entry.id);
  const isDefault = keyIds.length === 1 && keyIds[0] === "name";
  const representable =
    keys.length > 0 &&
    keys.every(
      (entry) =>
        STRING_KEY_TYPES.has(entry.columnType) && entry.id in cubeFields
    );
  if (!representable || isDefault) return {};
  return { keyIds, hasName: "name" in cubeFields };
}

function toNode(
  column: IColumn,
  cubeTypeName: string | undefined
): IDimensionNode | undefined {
  if (!cubeTypeName) return undefined;
  const { id, label, columnType, description, refTableId } = column;
  if (leafKind(columnType) !== "other") {
    return {
      id,
      label,
      columnType,
      description,
      refTableId,
      kind: "dimension",
    };
  }
  if (NAVIGATION_TYPES.has(columnType) && refTableId && column.refSchemaId) {
    return {
      id,
      label,
      columnType,
      description,
      kind: "navigation",
      refSchemaId: column.refSchemaId,
      refTableId,
      cubeTypeName,
      children: null,
    };
  }
  return undefined;
}

async function fetchCubeFields(
  schemaId: string,
  cubeTypeName: string
): Promise<CubeFields> {
  const data = await fetchGraphql(
    schemaId,
    `{__type(name:"${cubeTypeName}"){fields{name type{name}}}}`,
    {}
  );
  return parseCubeFields(data);
}

export async function loadRootNodes(
  schemaId: string,
  rootTableId: string
): Promise<IDimensionNode[]> {
  const [table, cubeFields] = await Promise.all([
    fetchTableMetadata(schemaId, rootTableId),
    fetchCubeFields(schemaId, `${rootTableId}_cube`),
  ]);
  return toDimensionNodes(schemaId, table, cubeFields);
}

export async function loadChildren(
  schemaId: string,
  node: INavigationNode
): Promise<IDimensionNode[]> {
  const [table, cubeFields] = await Promise.all([
    fetchTableMetadata(node.refSchemaId, node.refTableId),
    fetchCubeFields(schemaId, node.cubeTypeName),
  ]);
  return toDimensionNodes(schemaId, table, cubeFields);
}
