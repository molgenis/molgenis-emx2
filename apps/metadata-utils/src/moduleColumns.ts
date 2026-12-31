import type {
  columnValue,
  IColumn,
  IRow,
  ISchemaMetaData,
  ITableMetaData,
} from "./types";

export const isModuleSelector = (column: IColumn): boolean =>
  column.columnType === "MODULE" || column.columnType === "MODULE_ARRAY";

export const hasModuleColumn = (table: ITableMetaData): boolean =>
  table.columns.some(isModuleSelector);

export function withModuleColumns(
  table: ITableMetaData,
  schema: ISchemaMetaData
): ITableMetaData {
  const rootNames = new Set(
    table.columns.filter(isModuleSelector).map((column) => column.table)
  );
  const modules = [...rootNames].flatMap((name) => modulesBelow(name, schema));
  const columns = table.columns.map((column) =>
    isModuleSelector(column) && !column.allowedValues?.length
      ? {
          ...column,
          allowedValues: modulesBelow(column.table, schema).map(
            (module) => module.name
          ),
        }
      : column
  );
  return { ...table, columns: [...columns, ...modules.flatMap(moduleSection)] };
}

export function selectedModules(
  columns: IColumn[],
  schema: ISchemaMetaData,
  row: IRow
): Set<string> {
  const modules = modulesByName(schema);
  const selected = new Set<string>();
  function select(name: unknown) {
    const module = typeof name === "string" ? modules.get(name) : undefined;
    if (module && !selected.has(module.name)) {
      selected.add(module.name);
      module.inheritNames?.forEach(select);
    }
  }
  columns
    .filter(isModuleSelector)
    .flatMap((column): columnValue | columnValue[] => row[column.id])
    .forEach(select);
  return selected;
}

export function columnsOfSelectedModules(
  columns: IColumn[],
  schema: ISchemaMetaData,
  row: IRow
): IColumn[] {
  const modules = modulesByName(schema);
  const selected = selectedModules(columns, schema, row);
  return columns.filter(
    ({ table }) => !table || !modules.has(table) || selected.has(table)
  );
}

function modulesByName(schema: ISchemaMetaData): Map<string, ITableMetaData> {
  return new Map(
    schema.tables
      .filter((table) => table.tableType === "MODULE")
      .map((table) => [table.name, table])
  );
}

function modulesBelow(
  parentName: string | undefined,
  schema: ISchemaMetaData
): ITableMetaData[] {
  return schema.tables
    .filter(
      (table) =>
        table.tableType === "MODULE" &&
        table.inheritNames?.some((name) => name === parentName)
    )
    .flatMap((module) => [module, ...modulesBelow(module.name, schema)]);
}

function moduleSection(module: ITableMetaData): IColumn[] {
  const id = `module-${module.id}`;
  const own = module.columns.filter(
    (column) => !column.inherited && !column.id.startsWith("mg_")
  );
  const ownIds = new Set(own.map((column) => column.id));
  const ownOr = (groupId: string | undefined, fallback?: string) =>
    groupId && ownIds.has(groupId) ? groupId : fallback;
  return [
    {
      id,
      label: module.label,
      columnType: "SECTION",
      table: module.name,
      section: id,
    },
    // the server files a module column under the last section or heading of the root
    ...own.map((column) => ({
      ...column,
      section: ownOr(column.section, id),
      heading: ownOr(column.heading),
    })),
  ];
}
