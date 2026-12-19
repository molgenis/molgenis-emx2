import {
  isListDisplay,
  type IColumn,
  type ITableMetaData,
} from "../../../metadata-utils/src/types";
import fetchTableMetadata from "../composables/fetchTableMetadata";
import { keyColumns } from "./keyColumns";

const FILE_FRAGMENT = "{ id, size, filename, extension, url }";

interface ISchemaTable {
  schemaId: string;
  table: ITableMetaData;
}

export async function deriveRecordQuery(
  schemaId: string,
  tableId: string
): Promise<string> {
  const table = await fetchTableMetadata(schemaId, tableId);
  const fields = await selections(table.columns, (column) =>
    rootSelection(schemaId, column)
  );
  return `query ($filter: ${tableId}Filter) { ${tableId}(filter: $filter, limit: 1) { ${fields} } }`;
}

async function refTable(
  schemaId: string,
  column: IColumn,
  refTableId: string
): Promise<ISchemaTable> {
  const refSchemaId = column.refSchemaId ?? schemaId;
  return {
    schemaId: refSchemaId,
    table: await fetchTableMetadata(refSchemaId, refTableId),
  };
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
  if (
    !isListDisplay(column.display) ||
    !column.refTableId ||
    isOntology(column)
  ) {
    return columnSelection(schemaId, column);
  }
  const target = await refTable(schemaId, column, column.refTableId);
  const keyFields = await selections(keyColumns(target.table), (candidate) =>
    columnSelection(target.schemaId, candidate)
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
  const target = await refTable(schemaId, column, column.refTableId);
  return `${column.id} { ${await pathSelection(
    target,
    labelPaths(column.refLabel ?? column.refLabelDefault)
  )} }`;
}

function isOntology(column: IColumn): boolean {
  return column.columnType.startsWith("ONTOLOGY");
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
      if (!column.refTableId || isOntology(column)) {
        return columnSelection(schemaId, column);
      }
      const target = await refTable(schemaId, column, column.refTableId);
      const subPaths = paths
        .filter(([head, ...rest]) => head === column.id && rest.length > 0)
        .map(([, ...rest]) => rest);
      return `${column.id} { ${await pathSelection(target, subPaths)} }`;
    }
  );
}
