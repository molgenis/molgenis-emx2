import {
  isListDisplay,
  type IColumn,
  type ISchemaMetaData,
  type ITableMetaData,
} from "../../../metadata-utils/src/types";

export const NESTED_LIST_LIMIT = 10;

const FILE_FRAGMENT = "{ id, size, filename, extension, url }";

export function deriveRecordQuery(
  schema: ISchemaMetaData,
  tableId: string,
  listSchemas: ISchemaMetaData[] = []
): string {
  const fields = selectableColumns(findTable(schema, tableId).columns)
    .map((column) => rootSelection(schema, column, listSchemas))
    .join(" ");
  return `query ($filter: ${tableId}Filter) { ${tableId}(filter: $filter, limit: 1) { ${fields} } }`;
}

function findTable(schema: ISchemaMetaData, tableId: string): ITableMetaData {
  const table = schema.tables.find((candidate) => candidate.id === tableId);
  if (!table) {
    throw new Error(`Table ${tableId} not in schema ${schema.id}`);
  }
  return table;
}

function selectableColumns(columns: IColumn[]): IColumn[] {
  return columns.filter(
    (column) =>
      column.columnType !== "SECTION" &&
      column.columnType !== "HEADING" &&
      !column.id.startsWith("mg_")
  );
}

function rootSelection(
  schema: ISchemaMetaData,
  column: IColumn,
  listSchemas: ISchemaMetaData[]
): string {
  const listSchema = isForeign(schema, column)
    ? listSchemas.find((candidate) => candidate.id === column.refSchemaId)
    : schema;
  if (!isListDisplay(column.display) || !column.refTableId || !listSchema) {
    return columnSelection(schema, column);
  }
  const keyFields = selectableColumns(
    findTable(listSchema, column.refTableId).columns
  )
    .filter((candidate) => candidate.key === 1)
    .map((candidate) => columnSelection(listSchema, candidate))
    .join(" ");
  const limit = column.columnType === "REFBACK" ? "(limit: 1)" : "";
  return `${column.id}${limit} { ${keyFields} }`;
}

function columnSelection(schema: ISchemaMetaData, column: IColumn): string {
  if (column.columnType === "FILE") {
    return `${column.id} ${FILE_FRAGMENT}`;
  }
  if (isOntology(column)) {
    return `${column.id} { name label }`;
  }
  if (!column.refTableId) {
    return column.id;
  }
  const paths = labelPaths(column);
  return `${column.id} { ${
    isForeign(schema, column)
      ? pathTree(paths)
      : pathSelection(schema, column.refTableId, paths)
  } }`;
}

function isOntology(column: IColumn): boolean {
  return column.columnType.startsWith("ONTOLOGY");
}

function isForeign(schema: ISchemaMetaData, column: IColumn): boolean {
  return column.refSchemaId !== undefined && column.refSchemaId !== schema.id;
}

function pathTree(paths: string[][]): string {
  const heads = [...new Set(paths.map(([head]) => head))];
  return heads
    .map((head) => {
      const rest = paths
        .filter(([candidate, ...tail]) => candidate === head && tail.length)
        .map(([, ...tail]) => tail);
      return rest.length ? `${head} { ${pathTree(rest)} }` : head;
    })
    .join(" ");
}

function labelPaths(column: IColumn): string[][] {
  const template = column.refLabel ?? column.refLabelDefault ?? "";
  const expressions = [...template.matchAll(/\$\{([^}]*)\}/g)].map(
    (match) => match[1] ?? ""
  );
  return expressions.flatMap((expression) =>
    [...expression.matchAll(/[A-Za-z_$][\w$]*(?:\??\.[A-Za-z_$][\w$]*)*/g)].map(
      (match) => match[0].split(/\??\./)
    )
  );
}

function pathSelection(
  schema: ISchemaMetaData,
  tableId: string,
  paths: string[][]
): string {
  const columns = selectableColumns(findTable(schema, tableId).columns);
  // A path segment that is no column is JS in the template, such as toUpperCase; it drops out here.
  return columns
    .flatMap((column) => {
      const subPaths = paths
        .filter(([head, ...rest]) => head === column.id && rest.length > 0)
        .map(([, ...rest]) => rest);
      const named = paths.some(([head]) => head === column.id);
      if (column.key !== 1 && !named) {
        return [];
      }
      if (
        column.refTableId &&
        !isOntology(column) &&
        !isForeign(schema, column)
      ) {
        return [
          `${column.id} { ${pathSelection(
            schema,
            column.refTableId,
            subPaths
          )} }`,
        ];
      }
      return [columnSelection(schema, column)];
    })
    .join(" ");
}
