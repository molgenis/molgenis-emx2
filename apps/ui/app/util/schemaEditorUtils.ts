import type {
  ColumnType,
  IColumn,
  ITableMetaData,
} from "../../../metadata-utils/src/types";
export interface ILocalizedValue {
  locale: string;
  value: string;
}

export interface IEditorColumn {
  name: string;
  table: string;
  columnType: string;
  oldName?: string;
  drop?: boolean;
  position?: number;
  key?: number;
  labels?: ILocalizedValue[];
  descriptions?: ILocalizedValue[];
  semantics?: string[];
  refSchemaName?: string;
  refTableName?: string;
  refLinkName?: string;
  refBackName?: string;
  refLabel?: string;
  required?: string | boolean;
  readonly?: string | boolean;
  defaultValue?: string;
  validation?: string;
  visible?: string;
  computed?: string;
  formLabel?: string;
  cascadeDelete?: boolean;
  allowedValues?: string[];
  inherited?: boolean;
}

export interface IEditorTable {
  name: string;
  oldName?: string;
  drop?: boolean;
  tableType?: string;
  inheritName?: string;
  inheritSchemaName?: string;
  labels?: ILocalizedValue[];
  descriptions?: ILocalizedValue[];
  semantics?: string[];
  columns: IEditorColumn[];
  subclasses?: IEditorTable[];
}

export interface IEditorSchema {
  name: string;
  tables: IEditorTable[];
  ontologies: IEditorTable[];
}

export interface ISchemaResponse {
  name: string;
  tables?: IEditorTable[] | null;
}

export const COLUMN_TYPES = [
  "AUTO_ID",
  "BOOL",
  "BOOL_ARRAY",
  "CHECKBOX",
  "DATE",
  "DATE_ARRAY",
  "DATETIME",
  "DATETIME_ARRAY",
  "DECIMAL",
  "DECIMAL_ARRAY",
  "EMAIL",
  "EMAIL_ARRAY",
  "ENUM",
  "ENUM_ARRAY",
  "FILE",
  "HEADING",
  "HYPERLINK",
  "HYPERLINK_ARRAY",
  "INT",
  "INT_ARRAY",
  "JSON",
  "LONG",
  "LONG_ARRAY",
  "MULTISELECT",
  "NON_NEGATIVE_INT",
  "NON_NEGATIVE_INT_ARRAY",
  "ONTOLOGY",
  "ONTOLOGY_ARRAY",
  "PERIOD",
  "PERIOD_ARRAY",
  "RADIO",
  "REF",
  "REF_ARRAY",
  "REFBACK",
  "SELECT",
  "STRING",
  "STRING_ARRAY",
  "TEXT",
  "TEXT_ARRAY",
  "UUID",
  "UUID_ARRAY",
] as const;

export const REF_COLUMN_TYPES = [
  "REF",
  "REF_ARRAY",
  "REFBACK",
  "RADIO",
  "CHECKBOX",
  "SELECT",
  "MULTISELECT",
  "ONTOLOGY",
  "ONTOLOGY_ARRAY",
];
export const ONTOLOGY_COLUMN_TYPES = ["ONTOLOGY", "ONTOLOGY_ARRAY"];
export const ENUM_COLUMN_TYPES = ["ENUM", "ENUM_ARRAY"];
export const CASCADE_DELETE_COLUMN_TYPES = ["REF", "SELECT", "RADIO"];
export const REF_LINK_COLUMN_TYPES = ["REF", "REF_ARRAY"];
const REF_LINK_CANDIDATE_TYPES = [
  "REF",
  "REF_ARRAY",
  "RADIO",
  "SELECT",
  "MULTISELECT",
  "CHECKBOX",
];

const TABLE_NAME_REGEX = /^(?!.* _|.*_ )[a-zA-Z][a-zA-Z0-9 _]{0,30}$/;
const COLUMN_NAME_REGEX = /^(?!.* _|.*_ )[a-zA-Z][a-zA-Z0-9 _]{0,62}$/;
const COMPUTED_FIELDS = ["inherited"] as const;

export const SCHEMA_EDITOR_QUERY = `{
  _session { schemas }
  _settings(keys: ["locales"]) { key value }
  _schema {
    name
    tables {
      name tableType inheritName inheritSchemaName semantics
      labels { locale value }
      descriptions { locale value }
      columns {
        name table position columnType inherited key
        refSchemaName refTableName refLinkName refBackName refLabel
        required readonly defaultValue semantics validation visible computed
        formLabel cascadeDelete allowedValues
        labels { locale value }
        descriptions { locale value }
      }
    }
  }
}`;

export const REF_SCHEMA_QUERY = `{
  _schema {
    name
    tables {
      name tableType inheritName
      columns { name refTableName key }
    }
  }
}`;

export const SAVE_SCHEMA_MUTATION = `mutation change($tables: [MolgenisTableInput]) {
  change(tables: $tables) { message }
}`;

export function cloneDeep<T>(value: T): T {
  return JSON.parse(JSON.stringify(value));
}

export function toInheritSchemaName(
  selectedSchemaName: string | null | undefined,
  currentSchemaName: string
): string | undefined {
  if (!selectedSchemaName || selectedSchemaName === currentSchemaName) {
    return undefined;
  }
  return selectedSchemaName;
}

export function isCrossSchemaSubclass(
  table: IEditorTable,
  currentSchemaName: string
): boolean {
  return (
    Boolean(table.inheritName) &&
    Boolean(toInheritSchemaName(table.inheritSchemaName, currentSchemaName))
  );
}

export function isRootTable(
  table: IEditorTable,
  currentSchemaName: string
): boolean {
  return !table.inheritName || isCrossSchemaSubclass(table, currentSchemaName);
}

export function withSubclasses(rootTable: IEditorTable): IEditorTable[] {
  return [rootTable, ...(rootTable.subclasses ?? [])];
}

export function toEditorSchema(response: ISchemaResponse): IEditorSchema {
  const allTables = cloneDeep(response.tables ?? []);
  const dataTables = allTables
    .filter((table) => table.tableType !== "ONTOLOGIES")
    .map(
      (table): IEditorTable => ({
        ...table,
        oldName: table.name,
        columns: (table.columns ?? [])
          .filter((column) => !column.name.startsWith("mg_"))
          .filter((column) => !column.inherited)
          .map((column) => ({ ...column, oldName: column.name })),
      })
    );
  const ontologies = allTables
    .filter((table) => table.tableType === "ONTOLOGIES")
    .map(
      (table): IEditorTable => ({
        ...table,
        oldName: table.name,
        columns: table.columns ?? [],
      })
    );

  const rootTables = dataTables.filter((table) =>
    isRootTable(table, response.name)
  );
  rootTables.forEach((rootTable) => {
    const subclasses = subclassesOf(dataTables, rootTable.name, response.name);
    subclasses.forEach((subclass) => {
      rootTable.columns.push(...subclass.columns);
      subclass.columns = [];
    });
    if (subclasses.length) {
      rootTable.subclasses = subclasses;
    }
    rootTable.columns.sort((a, b) => (a.position ?? 0) - (b.position ?? 0));
  });
  return { name: response.name, tables: rootTables, ontologies };
}

function subclassesOf(
  tables: IEditorTable[],
  tableName: string,
  schemaName: string
): IEditorTable[] {
  const children = tables.filter(
    (table) =>
      table.inheritName === tableName &&
      !isCrossSchemaSubclass(table, schemaName)
  );
  return children.concat(
    children.flatMap((child) => subclassesOf(tables, child.name, schemaName))
  );
}

export function findLocalRootTable(
  schema: IEditorSchema,
  table: IEditorTable
): IEditorTable | undefined {
  if (isRootTable(table, schema.name)) {
    return undefined;
  }
  return schema.tables.find((candidate) =>
    withSubclasses(candidate).some((owner) => owner.name === table.inheritName)
  );
}

export function findRootTable(
  tables: IEditorTable[],
  tableName: string | undefined
): IEditorTable | undefined {
  if (tableName === undefined) {
    return undefined;
  }
  return tables.find((table) =>
    withSubclasses(table).some((owner) => owner.name === tableName)
  );
}

export function parentTableOptions(
  rootTable: IEditorTable,
  tableName: string | undefined
): string[] {
  const siblingNames = (rootTable.subclasses ?? [])
    .map((subclass) => subclass.name)
    .filter((name) => name !== tableName);
  return [rootTable.name, ...siblingNames];
}

export function resolveInheritName(
  currentInheritName: string | undefined,
  options: string[]
): string | undefined {
  return options.includes(currentInheritName ?? "")
    ? currentInheritName
    : options[0];
}

export function extendableTableNames(
  tables: IEditorTable[] | null | undefined
): string[] {
  const names = (tables ?? [])
    .filter((table) => table.tableType !== "ONTOLOGIES" && !table.drop)
    .flatMap((table) => withSubclasses(table).map((owner) => owner.name));
  return [...new Set(names)];
}

export function dataTableNames(schema: IEditorSchema): string[] {
  return schema.tables.flatMap((table) =>
    withSubclasses(table).map((owner) => owner.name)
  );
}

export function applyTableRename(
  rootTable: IEditorTable,
  previousName: string,
  newName: string
): void {
  if (previousName === newName) {
    return;
  }
  rootTable.columns
    .filter((column) => column.table === previousName)
    .forEach((column) => {
      column.table = newName;
    });
  (rootTable.subclasses ?? [])
    .filter((subclass) => subclass.inheritName === previousName)
    .forEach((subclass) => {
      subclass.inheritName = newName;
    });
}

export function updateTable(
  schema: IEditorSchema,
  original: IEditorTable,
  updated: IEditorTable
): void {
  const previousName = original.name;
  original.name = updated.name;
  original.labels = updated.labels;
  original.descriptions = updated.descriptions;
  original.semantics = updated.semantics;
  original.inheritName = updated.inheritName;
  const rootTable = findRootTable(schema.tables, updated.name);
  if (rootTable) {
    applyTableRename(rootTable, previousName, updated.name);
  }
}

export function toggleDropTable(
  schema: IEditorSchema,
  table: IEditorTable
): void {
  if (schema.ontologies.includes(table)) {
    toggleDrop(schema.ontologies, table);
  } else if (schema.tables.includes(table)) {
    toggleDrop(schema.tables, table);
  } else {
    const rootTable = findRootTable(schema.tables, table.name);
    if (!rootTable?.subclasses) {
      return;
    }
    if (table.oldName === undefined) {
      rootTable.columns = rootTable.columns.filter(
        (column) => column.table !== table.name
      );
    }
    toggleDrop(rootTable.subclasses, table);
    if (!rootTable.subclasses.length) {
      delete rootTable.subclasses;
    }
  }
}

export function addOntology(
  schema: IEditorSchema,
  ontology: IEditorTable
): void {
  schema.ontologies.push({ ...ontology, tableType: "ONTOLOGIES" });
}

export function replaceColumn(
  rootTable: IEditorTable,
  original: IEditorColumn,
  updated: IEditorColumn
): void {
  const index = rootTable.columns.indexOf(original);
  if (index !== -1) {
    rootTable.columns.splice(index, 1, updated);
  }
}

export function toggleDropColumn(
  rootTable: IEditorTable,
  column: IEditorColumn
): void {
  toggleDrop(rootTable.columns, column);
}

export function isColumnOwnerDropped(
  rootTable: IEditorTable,
  column: IEditorColumn
): boolean {
  const owner = withSubclasses(rootTable).find(
    (table) => table.name === column.table
  );
  return Boolean(owner?.drop);
}

export function tableNameError(
  schema: IEditorSchema,
  name: string | undefined,
  currentName?: string
): string | undefined {
  if (!name || !name.trim() || !TABLE_NAME_REGEX.test(name)) {
    return "Name is required and must start with a letter, followed by zero or more letters, numbers, spaces or underscores. A space immediately before or after an underscore is not allowed. The character limit is 31.";
  }
  const takenNames = [
    ...dataTableNames(schema),
    ...schema.ontologies.map((ontology) => ontology.name),
  ];
  if (name !== currentName && takenNames.includes(name)) {
    return "Name should be unique (no other table or ontology can have the same name)";
  }
  return undefined;
}

export function columnNameError(
  rootTable: IEditorTable | undefined,
  name: string | undefined,
  currentName?: string
): string | undefined {
  if (!name) {
    return "Name is required";
  }
  if (!COLUMN_NAME_REGEX.test(name)) {
    return "Name must start with a letter, followed by zero or more letters, numbers, spaces or underscores. A space immediately before or after an underscore is not allowed. The character limit is 63.";
  }
  const taken = (rootTable?.columns ?? []).some(
    (column) => column.name === name
  );
  if (name !== currentName && taken) {
    return "Name should be unique within the table";
  }
  return undefined;
}

export function addTable(schema: IEditorSchema, table: IEditorTable): void {
  const localRootTable = findLocalRootTable(schema, table);
  if (localRootTable) {
    localRootTable.subclasses = [table, ...(localRootTable.subclasses ?? [])];
  } else {
    schema.tables.push(table);
  }
}

export function toggleDrop<T extends { oldName?: string; drop?: boolean }>(
  list: T[],
  item: T
): void {
  if (item.oldName === undefined) {
    list.splice(list.indexOf(item), 1);
  } else if (item.drop) {
    delete item.drop;
  } else {
    item.drop = true;
  }
}

function isIncreasing(positions: (number | undefined)[]): boolean {
  return positions.every(
    (position, index) =>
      typeof position === "number" &&
      (index === 0 || position > (positions[index - 1] as number))
  );
}

function shiftPositionsFrom(columns: IEditorColumn[], index: number): void {
  let previous = columns[index - 1]?.position ?? -1;
  for (let i = index; i < columns.length; i++) {
    const column = columns[i]!;
    if (
      i > index &&
      typeof column.position === "number" &&
      column.position > previous
    ) {
      return;
    }
    column.position = previous + 1;
    previous = column.position;
  }
}

export function insertColumn(
  rootTable: IEditorTable,
  index: number,
  column: IEditorColumn
): void {
  rootTable.columns.splice(index, 0, column);
  shiftPositionsFrom(rootTable.columns, index);
}

export function moveColumn(
  rootTable: IEditorTable,
  fromIndex: number,
  toIndex: number
): void {
  if (toIndex < 0 || toIndex >= rootTable.columns.length) {
    return;
  }
  const first = Math.min(fromIndex, toIndex);
  const last = Math.max(fromIndex, toIndex);
  const positions = rootTable.columns
    .slice(first, last + 1)
    .map((column) => column.position);
  const [column] = rootTable.columns.splice(fromIndex, 1);
  rootTable.columns.splice(toIndex, 0, column!);
  if (isIncreasing(positions)) {
    rootTable.columns
      .slice(first, last + 1)
      .forEach((moved, offset) => (moved.position = positions[offset]));
  } else {
    shiftPositionsFrom(rootTable.columns, first);
  }
}

export function isRequired(column: IEditorColumn): boolean {
  return column.required === true || column.required === "true";
}

export function isReadonly(column: IEditorColumn): boolean {
  return column.readonly === true || column.readonly === "true";
}

export interface IColumnBadge {
  kind: "type" | "key" | "setting";
  label: string;
  value?: string;
}

export function columnBadges(
  column: IEditorColumn,
  schemaName?: string
): IColumnBadge[] {
  const badges: IColumnBadge[] = [
    { kind: "type", ...typeBadge(column, schemaName) },
  ];
  if (column.key) {
    badges.push({
      kind: "key",
      label: column.key === 1 ? "primary key" : `key ${column.key}`,
    });
  }
  if (isRequired(column)) {
    if (column.key !== 1) {
      badges.push({ kind: "setting", label: "required" });
    }
  } else if (column.required && column.required !== "false") {
    badges.push({
      kind: "setting",
      label: "required if",
      value: String(column.required),
    });
  }
  if (isReadonly(column)) {
    badges.push({ kind: "setting", label: "read-only" });
  }
  const settings: [string, string | undefined][] = [
    ["refBack", column.refBackName],
    ["refLink", column.refLinkName],
    ["refLabel", column.refLabel],
    ["default", column.defaultValue],
    ["computed", column.computed],
    ["visible if", column.visible],
    ["validation", column.validation],
  ];
  settings
    .filter(([, value]) => value)
    .forEach(([label, value]) => {
      badges.push({ kind: "setting", label, value });
    });
  return badges;
}

function typeBadge(
  column: IEditorColumn,
  schemaName?: string
): { label: string; value?: string } {
  const label = column.columnType.toLowerCase().replaceAll("_", " ");
  if (!column.refTableName) {
    return { label };
  }
  const refSchema =
    column.refSchemaName && column.refSchemaName !== schemaName
      ? `${column.refSchemaName}.`
      : "";
  return { label, value: `${refSchema}${column.refTableName}` };
}

export function filledValues(values?: ILocalizedValue[]): ILocalizedValue[] {
  return (values ?? []).filter((value) => value.value);
}

export function refTableOptions(
  tables: IEditorTable[],
  ontologies: IEditorTable[],
  columnType: string
): string[] {
  return ONTOLOGY_COLUMN_TYPES.includes(columnType)
    ? ontologies.map((table) => table.name)
    : extendableTableNames(tables);
}

export function refSchemaTableOptions(
  refSchemaTables: IEditorTable[],
  columnType: string
): string[] {
  const wantsOntology = ONTOLOGY_COLUMN_TYPES.includes(columnType);
  return refSchemaTables
    .filter((table) => (table.tableType === "ONTOLOGIES") === wantsOntology)
    .map((table) => table.name);
}

export function refLinkCandidates(
  rootTable: IEditorTable,
  columnName: string | undefined
): string[] {
  return rootTable.columns
    .filter(
      (column) =>
        REF_LINK_CANDIDATE_TYPES.includes(column.columnType) &&
        column.name !== columnName
    )
    .map((column) => column.name);
}

export function refBackCandidates(
  tables: IEditorTable[],
  fromTable: string | undefined,
  toTables: string[]
): string[] {
  if (!fromTable) {
    return [];
  }
  const rootTable = findRootTable(tables, fromTable);
  const columns = rootTable
    ? rootTable.columns.filter((column) =>
        ancestorNames(rootTable, fromTable).includes(column.table)
      )
    : tables.find((table) => table.name === fromTable)?.columns ?? [];
  return columns
    .filter((column) => toTables.includes(column.refTableName ?? ""))
    .map((column) => column.name);
}

function ancestorNames(rootTable: IEditorTable, tableName: string): string[] {
  const owners = withSubclasses(rootTable);
  const names: string[] = [];
  let current = owners.find((owner) => owner.name === tableName);
  while (current && !names.includes(current.name)) {
    names.push(current.name);
    const parentName = current.inheritName;
    current = owners.find((owner) => owner.name === parentName);
  }
  return names;
}

export function toSaveTables(
  schema: IEditorSchema,
  loadedSchema?: IEditorSchema
): IEditorTable[] {
  const tables = toAllSaveTables(schema);
  return loadedSchema
    ? onlyChanges(tables, toAllSaveTables(loadedSchema))
    : tables;
}

function stableJson(value: unknown): string {
  return JSON.stringify(value, (_key, nested) =>
    nested && typeof nested === "object" && !Array.isArray(nested)
      ? Object.fromEntries(
          Object.entries(nested).sort(([a], [b]) => a.localeCompare(b))
        )
      : nested
  );
}

function onlyChanges(
  tables: IEditorTable[],
  loadedTables: IEditorTable[]
): IEditorTable[] {
  const loadedByName = new Map(
    loadedTables.map((table) => [table.name, table])
  );
  return tables.flatMap((table) => {
    const loaded = loadedByName.get(table.oldName ?? table.name);
    if (!loaded || table.drop) {
      return [table];
    }
    const loadedColumns = new Map(
      loaded.columns.map((column) => [column.name, stableJson(column)])
    );
    const columns = table.columns.filter(
      (column) =>
        loadedColumns.get(column.oldName ?? column.name) !== stableJson(column)
    );
    const headerChanged =
      stableJson({ ...table, columns: [] }) !==
      stableJson({ ...loaded, columns: [] });
    return headerChanged || columns.length ? [{ ...table, columns }] : [];
  });
}

function toAllSaveTables(schema: IEditorSchema): IEditorTable[] {
  const copy = cloneDeep(schema);
  const tableMap: Record<string, IEditorTable> = {};
  copy.tables.forEach((rootTable) => {
    withSubclasses(rootTable).forEach((owner) => {
      tableMap[owner.name] = owner;
    });
  });
  copy.tables.forEach((rootTable) => {
    rootTable.columns.forEach((column) => {
      cleanValues(column);
      if (column.table !== rootTable.name) {
        const owner =
          tableMap[column.table] ??
          ({ name: column.table, columns: [] } as IEditorTable);
        owner.columns = owner.columns ?? [];
        owner.columns.push(column);
        tableMap[column.table] = owner;
      }
    });
    rootTable.columns = rootTable.columns.filter(
      (column) => column.table === rootTable.name
    );
  });
  Object.values(tableMap).forEach((table) => delete table.subclasses);
  return [...Object.values(tableMap), ...copy.ontologies]
    .map(removeComputedFields)
    .map(withCleanSemantics);
}

function withCleanSemantics(table: IEditorTable): IEditorTable {
  [table, ...table.columns].forEach((item) => {
    if (item.semantics) {
      item.semantics = item.semantics
        .map((semantic) => (semantic ?? "").trim())
        .filter((semantic) => semantic !== "");
    }
  });
  return table;
}

function removeComputedFields(table: IEditorTable): IEditorTable {
  table.columns = (table.columns ?? []).map((column) => {
    COMPUTED_FIELDS.forEach((field) => delete column[field]);
    return column;
  });
  return table;
}

function cleanValues(column: IEditorColumn): void {
  if (!ENUM_COLUMN_TYPES.includes(column.columnType)) {
    delete column.allowedValues;
  } else if (column.allowedValues) {
    column.allowedValues = column.allowedValues
      .map((value) => (value ?? "").trim())
      .filter((value) => value !== "");
  }
}

export function parseLocales(value: string | undefined): string[] {
  if (!value) {
    return ["en"];
  }
  try {
    const locales = JSON.parse(value);
    return Array.isArray(locales) && locales.length ? locales : ["en"];
  } catch {
    return ["en"];
  }
}

export function columnDragHandleId(tableName: string, position: number) {
  return `drag-column-${tableName}-${position}`;
}

export function anchorId(tableName: string): string {
  return `schema-table-${tableName.replaceAll(" ", "_")}`;
}

export async function fetchSchemaTables(
  schemaName: string
): Promise<IEditorTable[]> {
  const response = await $fetch<{
    data: { _schema: { tables?: IEditorTable[] | null } };
  }>(`/${schemaName}/graphql`, {
    method: "POST",
    body: { query: REF_SCHEMA_QUERY },
  });
  return response.data._schema.tables ?? [];
}

const TOP_OF_FORM = "mg_top_of_form";

function toIdentifier(name: string, firstUpper: boolean): string {
  return name
    .trim()
    .split(/\s+/)
    .map((word, index) => {
      const first =
        index > 0 || firstUpper
          ? word[0]!.toUpperCase()
          : word[0]!.toLowerCase();
      return first + word.slice(1);
    })
    .join("");
}

function localized(values: ILocalizedValue[] | undefined): string | undefined {
  const value =
    values?.find((entry) => entry.locale === "en" && entry.value) ??
    values?.find((entry) => entry.value);
  return value?.value;
}

function tableLineage(rootTable: IEditorTable, tableName: string): string[] {
  const byName = new Map(
    withSubclasses(rootTable).map((table) => [table.name, table])
  );
  const lineage: string[] = [];
  let current = byName.get(tableName);
  while (current && !lineage.includes(current.name)) {
    lineage.push(current.name);
    current = current.inheritName ? byName.get(current.inheritName) : undefined;
  }
  return lineage;
}

interface IRefLabelContext {
  schema: IEditorSchema;
  schemaId: string;
  otherSchemaTables: Record<string, IEditorTable[]>;
  referencingColumns: IEditorColumn[];
}

const MAX_REF_LABEL_DEPTH = 3;

function lookupTable(
  context: IRefLabelContext,
  schemaName: string,
  tableName: string
): IEditorTable | undefined {
  if (schemaName !== context.schemaId) {
    return context.otherSchemaTables[schemaName]?.find(
      (table) => table.name === tableName
    );
  }
  return findRootTable(
    [...context.schema.tables, ...context.schema.ontologies],
    tableName
  );
}

interface IKeyReference {
  columnName: string;
  referencedColumnName: string;
  targetTable: string;
  targetColumn: string;
  path: string[];
}

function primaryKeyColumns(table: IEditorTable): IEditorColumn[] {
  const keys = table.columns.filter(
    (column) => column.key === 1 && !column.drop
  );
  if (!keys.length && table.tableType === "ONTOLOGIES") {
    return [{ name: "name", table: table.name, columnType: "STRING" }];
  }
  return keys;
}

function keyReferences(
  context: IRefLabelContext,
  column: IEditorColumn,
  siblings: IEditorColumn[],
  schemaName: string,
  depth: number
): IKeyReference[] {
  const refSchemaName = column.refSchemaName ?? schemaName;
  const refTable = column.refTableName
    ? lookupTable(context, refSchemaName, column.refTableName)
    : undefined;
  if (!refTable || depth > MAX_REF_LABEL_DEPTH) {
    return [];
  }
  const keys = primaryKeyColumns(refTable);
  const refLink = column.refLinkName
    ? siblings.find((sibling) => sibling.name === column.refLinkName)
    : undefined;
  const refLinkReferences = refLink
    ? keyReferences(context, refLink, siblings, schemaName, depth + 1)
    : [];
  const references = keys.flatMap((key): IKeyReference[] => {
    const id = toIdentifier(key.name, false);
    if (!key.refTableName) {
      return [
        {
          columnName:
            keys.length > 1 ? `${column.name}.${key.name}` : column.name,
          referencedColumnName: key.name,
          targetTable: refTable.name,
          targetColumn: key.name,
          path: [id],
        },
      ];
    }
    const nested = keyReferences(
      context,
      key,
      refTable.columns,
      refSchemaName,
      depth + 1
    );
    return nested.map((reference) => {
      const overlap = refLinkReferences.find(
        (candidate) =>
          candidate.targetTable === reference.targetTable &&
          candidate.targetColumn === reference.targetColumn
      );
      return {
        columnName:
          overlap?.columnName ?? `${column.name}.${reference.columnName}`,
        referencedColumnName: reference.columnName,
        targetTable: reference.targetTable,
        targetColumn: reference.targetColumn,
        path: [id, ...reference.path],
      };
    });
  });
  const seen = new Set<string>();
  return references.filter((reference) => {
    if (seen.has(reference.columnName)) {
      return false;
    }
    seen.add(reference.columnName);
    return true;
  });
}

function defaultRefLabel(
  context: IRefLabelContext,
  column: IEditorColumn
): string | undefined {
  const refSchemaName = column.refSchemaName ?? context.schemaId;
  const refTable = lookupTable(context, refSchemaName, column.refTableName!);
  if (!refTable) {
    return undefined;
  }
  const excludedFields = new Set(
    primaryKeyColumns(refTable)
      .filter((key) => key.refTableName && key.refTableName === column.table)
      .flatMap((key) =>
        keyReferences(context, key, refTable.columns, refSchemaName, 1).map(
          (reference) => reference.columnName
        )
      )
  );
  const paths = keyReferences(
    context,
    column,
    context.referencingColumns,
    context.schemaId,
    0
  )
    .filter((reference) => reference.columnName.startsWith(column.name))
    .filter((reference) => !excludedFields.has(reference.referencedColumnName))
    .map((reference) => `\${${reference.path.join(".")}}`);
  return paths.length ? paths.join(" ") : undefined;
}

export function otherSchemaNames(
  schema: IEditorSchema,
  schemaId: string,
  tableName: string
): string[] {
  const names = (findRootTable(schema.tables, tableName)?.columns ?? [])
    .map((column) => column.refSchemaName)
    .filter((name): name is string => !!name && name !== schemaId);
  return [...new Set(names)];
}

function toFormColumn(
  context: IRefLabelContext,
  tableName: string,
  column: IEditorColumn
): IColumn {
  const isReference = column.refTableName !== undefined;
  return {
    id: toIdentifier(column.name, false),
    name: column.name,
    label: localized(column.labels) ?? column.name,
    description: localized(column.descriptions),
    columnType: column.columnType as ColumnType,
    table: column.table,
    inherited: column.table !== tableName,
    key: column.key,
    position: column.position,
    required: column.required,
    readonly:
      column.readonly === undefined ? undefined : String(column.readonly),
    defaultValue: column.defaultValue,
    validation: column.validation,
    visible: column.visible,
    computed: column.computed,
    formLabel: column.formLabel,
    allowedValues: column.allowedValues,
    semantics: column.semantics,
    refSchemaId: isReference
      ? column.refSchemaName ?? context.schemaId
      : undefined,
    refTableId: isReference
      ? toIdentifier(column.refTableName!, true)
      : undefined,
    refLinkId: column.refLinkName
      ? toIdentifier(column.refLinkName, false)
      : undefined,
    refBackId: column.refBackName
      ? toIdentifier(column.refBackName, false)
      : undefined,
    refLabel: column.refLabel,
    refLabelDefault: isReference ? defaultRefLabel(context, column) : undefined,
  };
}

function systemColumns(rootTable: IEditorTable): IColumn[] {
  const system: [string, ColumnType][] = [
    ["mg_draft", "BOOL"],
    ["mg_insertedBy", "STRING"],
    ["mg_insertedOn", "DATETIME"],
    ["mg_updatedBy", "STRING"],
    ["mg_updatedOn", "DATETIME"],
  ];
  if (withSubclasses(rootTable).length > 1) {
    system.push(["mg_tableclass", "STRING"]);
  }
  return system.map(([id, columnType]) => ({
    id,
    name: id,
    label: id,
    columnType,
    table: rootTable.name,
    readonly: id === "mg_tableclass" ? "true" : undefined,
  }));
}

export function toFormMetadata(
  schema: IEditorSchema,
  schemaId: string,
  tableName: string,
  otherSchemaTables: Record<string, IEditorTable[]> = {}
): ITableMetaData | undefined {
  const rootTable = findRootTable(schema.tables, tableName);
  const table = rootTable
    ? withSubclasses(rootTable).find((owner) => owner.name === tableName)
    : undefined;
  if (!rootTable || !table) {
    return undefined;
  }
  const lineage = tableLineage(rootTable, tableName);
  const editorColumns = rootTable.columns.filter(
    (column) => lineage.includes(column.table) && !column.drop
  );
  const context: IRefLabelContext = {
    schema,
    schemaId,
    otherSchemaTables,
    referencingColumns: editorColumns,
  };
  const columns = [
    ...editorColumns.map((column) => toFormColumn(context, tableName, column)),
    ...systemColumns(rootTable),
  ];
  return {
    id: toIdentifier(table.name, true),
    schemaId,
    name: table.name,
    label: localized(table.labels) ?? table.name,
    description: localized(table.descriptions),
    tableType: "DATA",
    columns: withSectionsAndHeadings(columns, table.name),
  };
}

function withSectionsAndHeadings(
  columns: IColumn[],
  tableName: string
): IColumn[] {
  let section = TOP_OF_FORM;
  let heading: string | undefined;
  const placed: IColumn[] = columns.map((column) => {
    if (column.columnType === "SECTION") {
      section = column.id;
      heading = undefined;
    } else if (column.columnType === "HEADING") {
      heading = column.id;
    }
    return { ...column, section, heading };
  });
  if (placed.length && placed[0]!.columnType !== "SECTION") {
    placed.unshift({
      id: TOP_OF_FORM,
      name: TOP_OF_FORM,
      label: "_top",
      columnType: "SECTION",
      section: TOP_OF_FORM,
      table: tableName,
    });
  }
  return placed;
}
