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
}

export interface IDimensionLeaf extends IDimensionNodeBase {
  kind: "dimension";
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

function toDimensionNodes(
  table: ITableMetaData,
  cubeFields: CubeFields
): IDimensionNode[] {
  return table.columns.flatMap((column) => {
    const node = toNode(column, cubeFields[column.id]);
    return node ? [node] : [];
  });
}

function toNode(
  column: IColumn,
  cubeTypeName: string | undefined
): IDimensionNode | undefined {
  if (!cubeTypeName) return undefined;
  const { id, label, columnType } = column;
  if (leafKind(columnType) !== "other") {
    return { id, label, columnType, kind: "dimension" };
  }
  if (
    NAVIGATION_TYPES.has(columnType) &&
    column.refTableId &&
    column.refSchemaId
  ) {
    return {
      id,
      label,
      columnType,
      kind: "navigation",
      refSchemaId: column.refSchemaId,
      refTableId: column.refTableId,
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
  return toDimensionNodes(table, cubeFields);
}

export async function loadChildren(
  schemaId: string,
  node: INavigationNode
): Promise<IDimensionNode[]> {
  const [table, cubeFields] = await Promise.all([
    fetchTableMetadata(node.refSchemaId, node.refTableId),
    fetchCubeFields(schemaId, node.cubeTypeName),
  ]);
  return toDimensionNodes(table, cubeFields);
}
