import {
  Kind,
  parse,
  valueFromASTUntyped,
  type FieldNode,
  type SelectionSetNode,
} from "graphql";
import type {
  ColumnType,
  IColumn,
} from "../../../../../metadata-utils/src/types";
import {
  toDimensionPath,
  type IDimensionPath,
  type IFieldNode,
} from "../../../../app/utils/dashboard/dimensionNodes";

type Term = string | null;
type Value = Term | Value[] | IRow;
interface IRow {
  [field: string]: Value;
}
interface IGroup {
  [field: string]: number | string | null | IGroup;
}
interface IVariant {
  key: string;
  out: IGroup;
}
type Filter = Record<string, unknown>;

const NULL_KEY = "￿";

export const SAMPLE_ROOTS = [
  { id: "Collections", label: "Collections" },
  { id: "Subpopulations", label: "Subpopulations" },
];

const spread = <T>(counts: [T, number][]): T[] =>
  counts.flatMap(([value, n]) => Array<T>(n).fill(value));

const designs = spread<Term>([
  ["Cohort", 24],
  ["Case-control", 14],
  ["Cross-sectional", 10],
  ["Registry", 6],
  ["Trial", 3],
  [null, 3],
]);
const statuses = spread<Term>([
  ["Active", 12],
  ["Completed", 9],
  ["Planned", 8],
  ["Paused", 6],
  ["Withdrawn", 5],
  ["Draft", 4],
  ["Review", 3],
  ["Closed", 3],
  ["Archived", 2],
  ["Merged", 2],
  ["Split", 1],
  ["Lost", 1],
  [null, 4],
]);
const countryPool = spread<string>([
  ["Netherlands", 30],
  ["Germany", 22],
  ["France", 16],
  ["Spain", 12],
  ["Italy", 10],
  ["Belgium", 8],
  ["Sweden", 6],
  ["Norway", 5],
  ["Denmark", 4],
  ["Finland", 3],
  ["Poland", 2],
  ["Austria", 1],
]);
const subpopulationStatuses = ["Open", "Closed", "Planned"];

function at<T>(list: T[], index: number): T {
  const item = list[index % list.length];
  if (item === undefined) throw new Error("The sample list is empty");
  return item;
}

const collections = Array.from({ length: 60 }, (_, i) => ({
  design: at(designs, i * 7),
  status: at(statuses, i * 11),
  countries:
    i % 17 === 0
      ? []
      : [
          ...new Set([
            at(countryPool, i * 13),
            ...(i % 2 === 0 ? [at(countryPool, i * 13 + 59)] : []),
            ...(i % 5 === 0 ? [at(countryPool, i * 13 + 83)] : []),
          ]),
        ],
  subpopulations: Array.from({ length: i % 4 }, (_, k) => ({
    status: subpopulationStatuses[(i + k) % 3]!,
  })),
}));

const rootRows: Record<string, IRow[]> = {
  Collections: collections,
  Subpopulations: collections.flatMap(({ countries, subpopulations }) =>
    subpopulations.map(({ status }) => ({ status, countries }))
  ),
};

const column = (
  id: string,
  label: string,
  columnType: ColumnType,
  description?: string
): IColumn => ({ id, label, columnType, description });

const status = column("status", "Status", "ONTOLOGY");
const design = column(
  "design",
  "Design",
  "ONTOLOGY",
  "How the study collects its data, for example as a cohort."
);
const countries = column(
  "countries",
  "Countries",
  "ONTOLOGY_ARRAY",
  "The countries where the participants live."
);
const subpopulations: IColumn = {
  ...column("subpopulations", "Subpopulations", "REFBACK"),
  refSchemaId: "catalogue-demo",
  refTableId: "Subpopulations",
};

export async function loadSamplePaths(
  rootTableId: string
): Promise<IDimensionPath[]> {
  const own = [status, countries];
  const paths =
    rootTableId === "Subpopulations"
      ? own.map((leaf) => toDimensionPath([], leaf))
      : [
          ...[...own, design].map((leaf) => toDimensionPath([], leaf)),
          ...own.map((leaf) => toDimensionPath([subpopulations], leaf)),
        ];
  return paths;
}

export async function loadSampleFields(
  rootTableId: string,
  trail: IColumn[]
): Promise<IFieldNode[]> {
  const parent = trail.map((column) => column.id).join("/");
  const columns = (await loadSamplePaths(rootTableId))
    .filter(
      (entry) =>
        entry.path.length === trail.length + 1 &&
        entry.path.slice(0, -1).join("/") === parent
    )
    .map((dimension): IFieldNode => ({ kind: "column", dimension }));
  const tables: IFieldNode[] =
    rootTableId === "Collections" && trail.length === 0
      ? [{ kind: "table", dimension: toDimensionPath([], subpopulations) }]
      : [];
  return [...columns, ...tables];
}

export async function sampleQuery(text: string): Promise<unknown> {
  const [operation] = parse(text).definitions;
  if (operation?.kind !== Kind.OPERATION_DEFINITION) {
    throw new Error("The sample groupBy answers queries only");
  }
  const [groupBy] = fieldsOf(operation.selectionSet);
  if (!groupBy) throw new Error("The sample groupBy found no groupBy field");
  const root = groupBy.name.value.replace(/_groupBy$/, "");
  const roots = rootRows[root];
  if (!roots) throw new Error(`The sample groupBy has no table ${root}`);
  const filter = argumentOf(groupBy, "filter");
  const groups = new Map<string, IGroup>();
  for (const row of roots.filter((entry) => passes(entry, filter))) {
    for (const { key, out } of variants(row, groupBy.selectionSet)) {
      const known = groups.get(key);
      if (known) addCounts(known, out);
      else groups.set(key, structuredClone(out));
    }
  }
  const grouping = fieldsOf(groupBy.selectionSet).some(
    (field) => field.name.value !== "_count" && !countsOnly(field)
  );
  if (groups.size === 0 && !grouping) {
    const [empty] = variants({}, groupBy.selectionSet);
    groups.set("", {
      ...empty?.out,
      ...("_count" in (empty?.out ?? {}) ? { _count: 0 } : {}),
    });
  }
  const [first] = filtersOf(argumentOf(groupBy, "orderby"));
  const byKey = isRecord(first) && !("_count" in first);
  const sorted = [...groups.entries()]
    .sort(
      ([keyA, a], [keyB, b]) =>
        (byKey ? 0 : countOf(b) - countOf(a)) || (keyA < keyB ? -1 : 1)
    )
    .map(([, out]) => out);
  const offset = numberOf(argumentOf(groupBy, "offset")) ?? 0;
  const limit = numberOf(argumentOf(groupBy, "limit"));
  const end = limit === undefined ? undefined : offset + limit;
  return { [groupBy.name.value]: sorted.slice(offset, end) };
}

const isRecord = (value: unknown): value is Filter =>
  typeof value === "object" && value !== null && !Array.isArray(value);
const isRow = (value: Value | undefined): value is IRow => isRecord(value);
const numberOf = (value: unknown) =>
  typeof value === "number" ? value : undefined;
const countOf = (group: IGroup) => numberOf(group._count) ?? 0;
const filtersOf = (value: unknown): unknown[] =>
  Array.isArray(value) ? value : [];

const fieldsOf = (set?: SelectionSetNode): FieldNode[] =>
  (set?.selections ?? []).filter(
    (selection): selection is FieldNode => selection.kind === Kind.FIELD
  );

function argumentOf(field: FieldNode, name: string): unknown {
  const found = field.arguments?.find((entry) => entry.name.value === name);
  return found && valueFromASTUntyped(found.value);
}

function variants(row: IRow, set?: SelectionSetNode): IVariant[] {
  const fields = fieldsOf(set);
  let combined: IVariant[] = [
    {
      key: "",
      out: fields.some((field) => field.name.value === "_count")
        ? { _count: 1 }
        : {},
    },
  ];
  for (const field of fields.filter((entry) => entry.name.value !== "_count")) {
    const options = countsOnly(field)
      ? [
          {
            key: "",
            out: { _count: new Set(asList(row[field.name.value])).size },
          },
        ]
      : fieldVariants(row[field.name.value], field);
    combined = combined.flatMap((base) =>
      options.map((option) => ({
        key: `${base.key}|${option.key}`,
        out: { ...base.out, [field.name.value]: option.out },
      }))
    );
  }
  return combined;
}

const asList = (value: Value | undefined): Value[] =>
  Array.isArray(value) ? value : value === undefined ? [] : [value];

const countsOnly = (field: FieldNode): boolean => {
  const inner = fieldsOf(field.selectionSet);
  return inner.length === 1 && inner[0]?.name.value === "_count";
};

function fieldVariants(
  value: Value | undefined,
  field: FieldNode
): { key: string; out: IGroup | null }[] {
  const filter = argumentOf(field, "filter");
  const members = Array.isArray(value)
    ? value.filter((member) => passes(member, filter))
    : [value ?? null];
  const merged = new Map<string, IGroup>();
  for (const member of members) {
    for (const { key, out } of memberVariants(member, field)) {
      const known = merged.get(key);
      if (known) addCounts(known, out);
      else merged.set(key, structuredClone(out));
    }
  }
  return merged.size === 0
    ? [{ key: NULL_KEY, out: null }]
    : [...merged.entries()].map(([key, out]) => ({ key, out }));
}

function memberVariants(member: Value, field: FieldNode): IVariant[] {
  if (typeof member === "string") {
    return [{ key: member, out: { name: member } }];
  }
  return isRow(member) ? variants(member, field.selectionSet) : [];
}

function addCounts(target: IGroup, source: IGroup) {
  for (const [field, value] of Object.entries(source)) {
    const known = target[field];
    if (typeof known === "number" && typeof value === "number") {
      target[field] = known + value;
    } else if (isRecord(known) && isRecord(value)) {
      addCounts(known, value);
    }
  }
}

function passes(row: Value, filter: unknown): boolean {
  if (!isRecord(filter)) return true;
  return Object.entries(filter).every(([key, condition]) => {
    if (key === "_and")
      return filtersOf(condition).every((f) => passes(row, f));
    if (key === "_or") return filtersOf(condition).some((f) => passes(row, f));
    return isRow(row) && matches(row[key] ?? null, condition);
  });
}

function matches(value: Value, condition: unknown): boolean {
  if (!isRecord(condition)) return false;
  if (!Array.isArray(value)) return matchesOne(value, condition);
  const { _is_null: isNull, ...rest } = condition;
  if (isNull !== undefined && (value.length === 0) !== isNull) return false;
  return (
    Object.keys(rest).length === 0 ||
    value.some((member) => matchesOne(member, rest))
  );
}

function matchesOne(value: Value, condition: Filter): boolean {
  if (isRow(value)) return passes(value, condition);
  return Object.entries(condition).every(([operator, operand]) => {
    if (operator === "_is_null") return (value === null) === operand;
    if (operator === "name")
      return isRecord(operand) && matchesOne(value, operand);
    if (operator === "equals") return value === operand;
    if (operator === "_match_any_including_children") {
      return filtersOf(operand).includes(value);
    }
    throw new Error(`The sample groupBy cannot filter with ${operator}`);
  });
}
