import {
  isListDisplay,
  type IColumn,
  type ITableMetaData,
} from "../../../metadata-utils/src/types";
import fetchMetadata from "../composables/fetchMetadata";

const FILE_FRAGMENT = "{ id, size, filename, extension, url }";

interface ISchemaTable {
  schemaId: string;
  table: ITableMetaData;
}

export async function deriveRecordQuery(
  schemaId: string,
  tableId: string
): Promise<string> {
  const table = await findTable(schemaId, tableId);
  const fields = await selections(table.columns, (column) =>
    rootSelection(schemaId, column)
  );
  return `query ($filter: ${tableId}Filter) { ${tableId}(filter: $filter, limit: 1) { ${fields} } }`;
}

async function findTable(
  schemaId: string,
  tableId: string
): Promise<ITableMetaData> {
  const schema = await fetchMetadata(schemaId);
  const table = schema.tables.find((candidate) => candidate.id === tableId);
  if (!table) {
    throw new Error(`Table ${tableId} not in schema ${schemaId}`);
  }
  return table;
}

async function refTable(
  schemaId: string,
  column: IColumn
): Promise<ISchemaTable | undefined> {
  if (!column.refTableId || isOntology(column)) {
    return undefined;
  }
  const refSchemaId = column.refSchemaId ?? schemaId;
  try {
    return {
      schemaId: refSchemaId,
      table: await findTable(refSchemaId, column.refTableId),
    };
  } catch {
    return undefined;
  }
}

async function selections(
  columns: IColumn[],
  select: (column: IColumn) => Promise<string>
): Promise<string> {
  const selected = await Promise.all(selectableColumns(columns).map(select));
  return selected.filter(Boolean).join(" ");
}

function selectableColumns(columns: IColumn[]): IColumn[] {
  return columns.filter(
    (column) =>
      column.columnType !== "SECTION" &&
      column.columnType !== "HEADING" &&
      !column.id.startsWith("mg_")
  );
}

async function rootSelection(
  schemaId: string,
  column: IColumn
): Promise<string> {
  if (!isListDisplay(column.display)) {
    return columnSelection(schemaId, column);
  }
  const target = await refTable(schemaId, column);
  if (!target) {
    return columnSelection(schemaId, column);
  }
  const keyFields = await selections(
    target.table.columns.filter((candidate) => candidate.key === 1),
    (candidate) => columnSelection(target.schemaId, candidate)
  );
  const limit = column.columnType === "REFBACK" ? "(limit: 1)" : "";
  return `${column.id}${limit} { ${keyFields} }`;
}

async function columnSelection(
  schemaId: string,
  column: IColumn
): Promise<string> {
  if (column.columnType === "FILE") {
    return `${column.id} ${FILE_FRAGMENT}`;
  }
  if (isOntology(column)) {
    return `${column.id} { name label }`;
  }
  if (!column.refTableId) {
    return column.id;
  }
  const target = await refTable(schemaId, column);
  return target
    ? `${column.id} { ${await pathSelection(
        target,
        labelPaths(column.refLabel ?? column.refLabelDefault)
      )} }`
    : unreadSelection(column);
}

function isOntology(column: IColumn): boolean {
  return column.columnType.startsWith("ONTOLOGY");
}

// Without the target table no path can be checked, so only the default label's key paths are safe.
function unreadSelection(column: IColumn): string {
  const paths = labelPaths(column.refLabelDefault);
  return paths.length ? `${column.id} { ${pathTree(paths)} }` : "";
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

function labelPaths(template = ""): string[][] {
  const expressions = [...template.matchAll(/\$\{([^}]*)\}/g)].map(
    (match) => match[1] ?? ""
  );
  return expressions.flatMap((expression) =>
    [...expression.matchAll(/[A-Za-z_$][\w$]*(?:\??\.[A-Za-z_$][\w$]*)*/g)].map(
      (match) => match[0].split(/\??\./)
    )
  );
}

async function pathSelection(
  { schemaId, table }: ISchemaTable,
  paths: string[][]
): Promise<string> {
  // A path segment that is no column is JS in the template, such as toUpperCase; it drops out here.
  return selections(
    table.columns.filter(
      (column) => column.key === 1 || paths.some(([head]) => head === column.id)
    ),
    async (column) => {
      const target = await refTable(schemaId, column);
      if (!target) {
        return columnSelection(schemaId, column);
      }
      const subPaths = paths
        .filter(([head, ...rest]) => head === column.id && rest.length > 0)
        .map(([, ...rest]) => rest);
      return `${column.id} { ${await pathSelection(target, subPaths)} }`;
    }
  );
}
