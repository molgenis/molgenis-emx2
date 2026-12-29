import type { ColumnType, IColumn } from "../../../../metadata-utils/src/types";
import type { IListboxOption } from "../../../types/listbox";
import fetchGraphql from "../../composables/fetchGraphql";
import fetchTableMetadata from "../../composables/fetchTableMetadata";
import { leafKind, type ICubeColumn } from "./leaf";

export interface IDimensionPath extends IListboxOption {
  value: string;
  label: string;
  path: string[];
  columns: ICubeColumn[];
}

type CubeTypes = Record<string, Record<string, string>>;

interface IIntrospection {
  __schema: {
    types: {
      name: string;
      fields: { name: string; type: { name: string } }[] | null;
    }[];
  };
}

const MAX_TABLES = 3;
const REF_TYPES = new Set<ColumnType>([
  "REF",
  "REF_ARRAY",
  "REFBACK",
  "SELECT",
  "MULTISELECT",
]);
const KEYED_TYPES = new Set<ColumnType>(["RADIO", "CHECKBOX"]);
const STRING_KEY_TYPES = new Set<ColumnType>([
  "STRING",
  "TEXT",
  "EMAIL",
  "HYPERLINK",
  "AUTO_ID",
]);

// The backend refuses a second __Type.fields in one query, so one request takes every type.
const CUBE_TYPES_QUERY = "{__schema{types{name fields{name type{name}}}}}";

const cubeTypesBySchema = new Map<string, Promise<CubeTypes>>();

const termOrderByTable = new Map<string, Promise<boolean>>();

export function resetCubeTypes() {
  cubeTypesBySchema.clear();
  termOrderByTable.clear();
}

function termsCarryOrder(schemaId: string, tableId: string): Promise<boolean> {
  const key = `${schemaId}/${tableId}`;
  const known = termOrderByTable.get(key);
  if (known) return known;
  const asking = fetchGraphql(
    schemaId,
    `{${tableId}_agg{max{order}}}`,
    {}
  ).then(
    (data) => data[`${tableId}_agg`]?.max?.order != null,
    (reason) => {
      termOrderByTable.delete(key);
      console.error(`Could not read the term order of ${key}`, reason);
      return false;
    }
  );
  termOrderByTable.set(key, asking);
  return asking;
}

function fetchCubeTypes(schemaId: string): Promise<CubeTypes> {
  const known = cubeTypesBySchema.get(schemaId);
  if (known) return known;
  const loading = readCubeTypes(schemaId);
  cubeTypesBySchema.set(schemaId, loading);
  loading.catch(() => cubeTypesBySchema.delete(schemaId));
  return loading;
}

async function readCubeTypes(schemaId: string): Promise<CubeTypes> {
  const data: IIntrospection = await fetchGraphql(
    schemaId,
    CUBE_TYPES_QUERY,
    {}
  );
  return Object.fromEntries(
    data.__schema.types
      .filter(
        (type) =>
          (type.name.endsWith("_cube") || type.name.endsWith("_cube_linked")) &&
          type.fields
      )
      .map((type) => [
        type.name,
        Object.fromEntries(
          (type.fields ?? []).map((field) => [field.name, field.type.name])
        ),
      ])
  );
}

export function matchingPaths(
  paths: IDimensionPath[],
  term: string | undefined
): IDimensionPath[] {
  const needle = (term ?? "").toLowerCase();
  return paths.filter((entry) => entry.label.toLowerCase().includes(needle));
}

export function sortPaths(paths: IDimensionPath[]): IDimensionPath[] {
  return paths.sort(
    (a, b) => a.path.length - b.path.length || a.label.localeCompare(b.label)
  );
}

export async function loadDimensionPaths(
  schemaId: string,
  rootTableId: string
): Promise<IDimensionPath[]> {
  const cubeTypes = await fetchCubeTypes(schemaId);
  const rootType = cubeTypes[`${rootTableId}_cube`];
  if (!rootType) return [];
  const root = await fetchTableMetadata(schemaId, rootTableId);
  const found = await pathsIn(
    cubeTypes,
    root.columns,
    rootType,
    [],
    [`${schemaId}/${rootTableId}`]
  );
  return sortPaths(found);
}

async function pathsIn(
  cubeTypes: CubeTypes,
  columns: IColumn[],
  cubeType: Record<string, string>,
  trail: IColumn[],
  seen: string[]
): Promise<IDimensionPath[]> {
  const found: IDimensionPath[] = [];
  const before = trail.at(-1);
  for (const column of columns) {
    if (before && mirrors(before, column)) continue;
    const fieldType = cubeType[column.id];
    if (!fieldType) continue;
    if (leafKind(column.columnType) !== "other") {
      const exposed = cubeTypes[fieldType] ?? {};
      found.push(toDimensionPath(trail, await withKeys(column, exposed)));
      continue;
    }
    const { refSchemaId, refTableId } = column;
    const refType = cubeTypes[fieldType];
    const target = `${refSchemaId}/${refTableId}`;
    if (
      REF_TYPES.has(column.columnType) &&
      refSchemaId &&
      refTableId &&
      refType &&
      trail.length + 1 < MAX_TABLES &&
      !seen.includes(target)
    ) {
      const table = await fetchTableMetadata(refSchemaId, refTableId);
      found.push(
        ...(await pathsIn(
          cubeTypes,
          table.columns,
          refType,
          [...trail, column],
          [...seen, target]
        ))
      );
    }
  }
  return found;
}

function mirrors(before: IColumn, next: IColumn): boolean {
  return (
    (before.columnType === "REFBACK" && before.refBackId === next.id) ||
    (next.columnType === "REFBACK" && next.refBackId === before.id)
  );
}

async function withKeys(
  column: IColumn,
  exposed: Record<string, string>
): Promise<ICubeColumn> {
  if (
    leafKind(column.columnType) === "term" &&
    !KEYED_TYPES.has(column.columnType)
  ) {
    const { refSchemaId, refTableId } = column;
    return "order" in exposed &&
      refSchemaId &&
      refTableId &&
      (await termsCarryOrder(refSchemaId, refTableId))
      ? { ...column, hasOrder: true }
      : column;
  }
  if (
    !KEYED_TYPES.has(column.columnType) ||
    !column.refSchemaId ||
    !column.refTableId
  ) {
    return column;
  }
  const target = await fetchTableMetadata(
    column.refSchemaId,
    column.refTableId
  );
  const keys = target.columns
    .filter((entry) => entry.key === 1)
    .sort((a, b) => (a.position ?? 0) - (b.position ?? 0));
  const keyIds = keys.map((entry) => entry.id);
  const isDefault = keyIds.length === 1 && keyIds[0] === "name";
  const representable =
    keys.length > 0 &&
    keys.every(
      (entry) => STRING_KEY_TYPES.has(entry.columnType) && entry.id in exposed
    );
  return representable && !isDefault
    ? { ...column, keyIds, hasName: "name" in exposed }
    : column;
}

export function toDimensionPath(
  trail: IColumn[],
  leaf: ICubeColumn
): IDimensionPath {
  const columns = [...trail, leaf];
  return {
    value: columns.map((column) => column.id).join("/"),
    path: columns.map((column) => column.id),
    label: columns.map((column) => column.label).join(" › "),
    secondary: leaf.columnType.toLowerCase(),
    ...(leaf.description ? { description: leaf.description } : {}),
    columns,
  };
}
