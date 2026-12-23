import { columnValueToString } from "./columnValueToString";
import type { IGraphQLFilter } from "../../types/filters";
import type { ITreeNode } from "../../types/types";
import { getColumnIds } from "../composables/fetchTableData";
import { setNestedValue } from "./buildGqlFilter";
import { BOOL_LABELS, isBoolColumnType } from "./filterUtils";
import { getPrimaryKey } from "./getPrimaryKey";
import { buildFilterArg, serializeFilterForQuery } from "./serializeFilter";

export interface CountedOption extends Omit<ITreeNode, "children"> {
  count: number;
  children?: CountedOption[];
  keyObject?: Record<string, any>;
}

export interface FetchCountsResult {
  options: CountedOption[];
  saturated: boolean;
}

interface KeyFieldExpansion {
  fields: string;
  tableId: string;
  schemaId: string;
}

export async function fetchCounts(
  schemaId: string,
  tableId: string,
  columnId: string,
  columnType: string,
  crossFilter: IGraphQLFilter,
  fetcher: (schemaId: string, query: string, variables: any) => Promise<any>,
  refTableId?: string | null,
  refSchemaId?: string | null,
  refLabel?: string | null
): Promise<FetchCountsResult> {
  if (isBoolColumnType(columnType)) {
    const options = await fetchBoolCounts(
      schemaId,
      tableId,
      columnId,
      crossFilter,
      fetcher
    );
    return { options, saturated: false };
  }

  if (
    columnType === "RADIO" ||
    columnType === "CHECKBOX" ||
    columnType === "REF" ||
    columnType === "REF_ARRAY" ||
    columnType === "REFBACK" ||
    columnType === "SELECT" ||
    columnType === "MULTISELECT"
  ) {
    let keyExpansion: KeyFieldExpansion | undefined;
    if (refTableId) {
      const keySchemaId = refSchemaId ?? schemaId;
      const fields = (await getColumnIds(keySchemaId, refTableId, 1)).trim();
      if (fields) {
        keyExpansion = { fields, tableId: refTableId, schemaId: keySchemaId };
      }
    }
    const { options, saturated } = await fetchFlatGroupBy(
      schemaId,
      tableId,
      columnId,
      crossFilter,
      fetcher,
      keyExpansion,
      refLabel
    );
    return { options, saturated };
  }

  return { options: [], saturated: false };
}

export const GROUP_BY_SATURATION_THRESHOLD = 500;

const BOOL_COUNT_CHOICES = [
  { alias: "yes", name: "true", columnFilter: { equals: [true] } },
  { alias: "no", name: "false", columnFilter: { equals: [false] } },
  { alias: "empty", name: "_null_", columnFilter: { is_null: true } },
];

async function fetchBoolCounts(
  schemaId: string,
  tableId: string,
  columnId: string,
  crossFilter: IGraphQLFilter,
  fetcher: (schemaId: string, query: string, variables: any) => Promise<any>
): Promise<CountedOption[]> {
  const segments = columnId.split(".");
  const aliases = BOOL_COUNT_CHOICES.map(({ alias, columnFilter }) => {
    const filter: IGraphQLFilter = structuredClone(crossFilter);
    setNestedValue(filter, segments, columnFilter);
    return `${alias}: ${tableId}_agg(filter: {${serializeFilterForQuery(
      filter
    )}}) { count }`;
  });
  const data = await fetcher(
    schemaId,
    `{
    ${aliases.join("\n    ")}
  }`,
    null
  );
  return BOOL_COUNT_CHOICES.map(({ alias, name }) => ({
    name,
    label: BOOL_LABELS[name],
    count: data?.[alias]?.count ?? 0,
  }));
}

async function fetchFlatGroupBy(
  schemaId: string,
  tableId: string,
  columnId: string,
  crossFilter: IGraphQLFilter,
  fetcher: (schemaId: string, query: string, variables: any) => Promise<any>,
  keyFieldExpansion?: KeyFieldExpansion,
  refLabel?: string | null
): Promise<FetchCountsResult> {
  const filterArg = buildFilterArg(crossFilter);
  const segments = columnId.split(".");

  let fieldSelection: string;
  if (keyFieldExpansion) {
    const leaf = `{ ${keyFieldExpansion.fields} }`;
    fieldSelection =
      segments.length > 1
        ? buildNestedField(segments, leaf)
        : `${columnId} ${leaf}`;
  } else {
    fieldSelection =
      segments.length > 1 ? buildNestedField(segments, "") : columnId;
  }

  let rows: any[];
  try {
    rows = await fireGroupByQuery(
      schemaId,
      tableId,
      fieldSelection,
      filterArg,
      fetcher
    );
  } catch {
    return { options: [], saturated: false };
  }

  const saturated = rows.length >= GROUP_BY_SATURATION_THRESHOLD;
  const mappedOptions = await Promise.all(
    rows.map(async (row): Promise<CountedOption | null> => {
      const val =
        segments.length > 1 ? getNestedValue(row, segments) : row[columnId];
      if (keyFieldExpansion) {
        if (val === null || val === undefined || typeof val !== "object")
          return null;
        const entries = Object.entries(val).filter(
          ([, v]) => v !== null && v !== undefined
        );
        if (entries.length === 0) return null;
        const keyObject = await getPrimaryKey(
          val,
          keyFieldExpansion.tableId,
          keyFieldExpansion.schemaId
        );
        const name = refLabel
          ? columnValueToString(val as any, refLabel) ?? ""
          : entries.length === 1
          ? String(entries[0]![1])
          : entries.map(([, v]) => String(v)).join(", ");
        return { name, keyObject, count: row.count };
      }
      if (val === null || val === undefined) return null;
      return { name: String(val), count: row.count };
    })
  );
  const options = mappedOptions.filter(
    (option): option is CountedOption => option !== null
  );
  return { options, saturated };
}

function buildNestedField(segments: string[], leaf: string): string {
  if (segments.length === 1) return `${segments[0]}${leaf ? " " + leaf : ""}`;
  return `${segments[0]} { ${buildNestedField(segments.slice(1), leaf)} }`;
}

function getNestedValue(row: any, segments: string[]): any {
  let current = row;
  for (const seg of segments) {
    if (current == null) return null;
    current = current[seg];
  }
  return current;
}

async function fireGroupByQuery(
  schemaId: string,
  tableId: string,
  fieldSelection: string,
  filterArg: string,
  fetcher: (schemaId: string, query: string, variables: any) => Promise<any>
): Promise<any[]> {
  const query = `{
    ${tableId}_groupBy${filterArg} {
      count
      ${fieldSelection}
    }
  }`;
  const data = await fetcher(schemaId, query, null);
  return data?.[`${tableId}_groupBy`] ?? [];
}
