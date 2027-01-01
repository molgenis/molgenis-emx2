import type { ColumnType, IColumn } from "../../../../metadata-utils/src/types";
import type { IListboxOption } from "../../../types/listbox";
import fetchGraphql from "../../composables/fetchGraphql";
import fetchTableMetadata from "../../composables/fetchTableMetadata";
import { leafKind, type IGroupByColumn } from "./leaf";

export interface IDimensionPath extends IListboxOption {
  value: string;
  label: string;
  path: string[];
  columns: IGroupByColumn[];
}

type GroupByTypes = Record<string, Record<string, string>>;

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
const GROUP_BY_TYPES_QUERY = "{__schema{types{name fields{name type{name}}}}}";

const groupByTypesBySchema = new Map<string, Promise<GroupByTypes>>();

const termOrderByTable = new Map<string, Promise<boolean>>();

export function resetGroupByTypes() {
  groupByTypesBySchema.clear();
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

function fetchGroupByTypes(schemaId: string): Promise<GroupByTypes> {
  const known = groupByTypesBySchema.get(schemaId);
  if (known) return known;
  const loading = readGroupByTypes(schemaId);
  groupByTypesBySchema.set(schemaId, loading);
  loading.catch(() => groupByTypesBySchema.delete(schemaId));
  return loading;
}

async function readGroupByTypes(schemaId: string): Promise<GroupByTypes> {
  const data: IIntrospection = await fetchGraphql(
    schemaId,
    GROUP_BY_TYPES_QUERY,
    {}
  );
  return Object.fromEntries(
    data.__schema.types
      .filter(
        (type) =>
          (type.name.endsWith("_groupBy") ||
            type.name.endsWith("_groupBy_linked")) &&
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

export interface IFieldNode {
  kind: "column" | "table";
  dimension: IDimensionPath;
}

export async function loadDimensionPaths(
  schemaId: string,
  rootTableId: string
): Promise<IDimensionPath[]> {
  return sortPaths(await pathsIn(schemaId, rootTableId, []));
}

async function pathsIn(
  schemaId: string,
  rootTableId: string,
  trail: IColumn[]
): Promise<IDimensionPath[]> {
  const found: IDimensionPath[] = [];
  for (const { kind, dimension } of await loadFields(
    schemaId,
    rootTableId,
    trail
  )) {
    if (kind === "column") found.push(dimension);
    else if (trail.length + 1 < MAX_TABLES) {
      found.push(...(await pathsIn(schemaId, rootTableId, dimension.columns)));
    }
  }
  return found;
}

export async function loadFields(
  schemaId: string,
  rootTableId: string,
  trail: IColumn[] = []
): Promise<IFieldNode[]> {
  const groupByTypes = await fetchGroupByTypes(schemaId);
  let groupByType: Record<string, string> | undefined =
    groupByTypes[`${rootTableId}_groupBy`];
  const seen = [`${schemaId}/${rootTableId}`];
  for (const column of trail) {
    groupByType = groupByTypes[groupByType?.[column.id] ?? ""];
    seen.push(`${column.refSchemaId}/${column.refTableId}`);
  }
  const here = trail.at(-1);
  const tableSchemaId = here ? here.refSchemaId : schemaId;
  const tableId = here ? here.refTableId : rootTableId;
  if (!groupByType || !tableSchemaId || !tableId) return [];
  const table = await fetchTableMetadata(tableSchemaId, tableId);
  const nodes: IFieldNode[] = [];
  for (const column of table.columns) {
    if (here && mirrors(here, column)) continue;
    const fieldType = groupByType[column.id];
    if (!fieldType) continue;
    if (leafKind(column.columnType) !== "other") {
      const exposed = groupByTypes[fieldType] ?? {};
      nodes.push({
        kind: "column",
        dimension: toDimensionPath(trail, await withKeys(column, exposed)),
      });
    } else if (
      REF_TYPES.has(column.columnType) &&
      column.refSchemaId &&
      column.refTableId &&
      groupByTypes[fieldType] &&
      !seen.includes(`${column.refSchemaId}/${column.refTableId}`)
    ) {
      nodes.push({
        kind: "table",
        dimension: toDimensionPath(trail, column),
      });
    }
  }
  return nodes;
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
): Promise<IGroupByColumn> {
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
  leaf: IGroupByColumn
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
