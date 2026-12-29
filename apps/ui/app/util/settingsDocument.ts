import type { IRow, ITableMetaData } from "../../../metadata-utils/src/types";

export interface SettingsDefinition {
  root: string;
  custom: string;
  tables: ITableMetaData[];
}

type KeyKind = "id" | "name";

function asValues(value: unknown, key: string): IRow {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    throw new Error(`'${key}' must hold names with values`);
  }
  return value as IRow;
}

const isBlank = (value: unknown) =>
  value === null ||
  value === undefined ||
  value === "" ||
  (Array.isArray(value) && value.length === 0);

/** Renames the keys between YAML (names) and JSON (ids) and leaves out blank values. */
export function translateSettings(
  values: unknown,
  definition: SettingsDefinition,
  from: KeyKind,
  to: KeyKind,
  tableId: string = definition.root
): IRow {
  const table = definition.tables.find((table) => table.id === tableId);
  const entries = Object.entries(asValues(values, table?.label ?? tableId));

  return Object.fromEntries<any>(
    entries.flatMap(([key, value]) => {
      if (isBlank(value)) return [];
      if (tableId === definition.root && key === "custom") {
        const custom = translateSettings(
          value,
          definition,
          from,
          to,
          definition.custom
        );
        return Object.keys(custom).length ? [[key, custom]] : [];
      }
      const column = table?.columns.find(
        (column) => (from === "id" ? column.id : column.name) === key
      );
      // unknown keys pass through, so the server can refuse them
      if (!column) return [[key, value]];
      const newKey = to === "id" ? column.id : column.name!;
      if (column.columnType !== "PARTS") return [[newKey, value]];
      if (!Array.isArray(value)) throw new Error(`'${key}' must be a list`);
      return [
        [
          newKey,
          value.map((item) =>
            translateSettings(item, definition, from, to, column.refTableId!)
          ),
        ],
      ];
    })
  );
}
