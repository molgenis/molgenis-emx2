import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubeRow } from "../../../types/cube";
import {
  computeNone,
  computeRest,
  isListColumn,
  mapGroups,
  readDimensionValue,
} from "./dimension";
import {
  andFilters,
  groupFilter,
  orFilters,
  hasListNode,
  parentNodeFilters,
  parentTopFilters,
  type CubeFilter,
  type ICubeParent,
} from "./filter";
import { leafKind, splitLeaf } from "./leaf";
import { toGraphqlLiteral } from "./query";

export interface IPivotAxis {
  columns: IColumn[];
  shown: (string | null)[];
}

export interface ICellQueryOptions {
  filter?: CubeFilter;
  parents?: ICubeParent[];
}

export interface IAxisGroup {
  key: string;
  label: string;
  id: string | null;
  kind: "group" | "rest" | "none";
  count: number;
  hidden: boolean;
}

export interface ICell {
  root: number;
  parts: number[];
}

export interface IPivotColumn {
  key: string;
  label: string;
  selectable: boolean;
  selected: boolean;
  zoom: boolean;
}

export interface IPivotRow {
  key: string;
  label: string;
  depth: number;
  selectable: boolean;
  selected: boolean;
  canExpand: boolean;
  zoom: boolean;
  expanded: boolean;
  cells: (string | null)[];
  total: string | null;
}

export interface IPivotTotals {
  cells: (string | null)[];
  total: string | null;
}

export interface INodePath {
  path: string[];
  label: string;
}

export const ALL_COLUMN: IAxisGroup = {
  key: "all",
  label: "Count",
  id: "all",
  kind: "group",
  count: 0,
  hidden: false,
};

interface ISelectionNode {
  children: Map<string, ISelectionNode>;
  filters: Map<string, CubeFilter>;
  tail: string | null;
}

export function buildCellQuery(
  rootTableId: string,
  rows: IPivotAxis | undefined,
  columns: IPivotAxis | undefined,
  options: ICellQueryOptions = {}
): string {
  const axes = [rows, columns].filter((axis) => axis !== undefined);
  const parents = options.parents ?? [];
  const filter = andFilters(
    options.filter,
    ...parentTopFilters(
      parents,
      axes.map((axis) => axis.columns)
    ),
    ...axes.map((axis) =>
      hasListNode(axis.columns)
        ? undefined
        : orFilters(axis.shown.map((id) => groupFilter(axis.columns, id)))
    )
  );
  const top = newNode();
  axes.forEach((axis) => insertAxis(top, axis, parents));
  const args = filter ? `(filter:${toGraphqlLiteral(filter)})` : "";
  return `{${rootTableId}_cube${args}{_count ${renderChildren(top)}}}`;
}

function newNode(): ISelectionNode {
  return { children: new Map(), filters: new Map(), tail: null };
}

function leafTail(leaf: IColumn): string {
  switch (leafKind(leaf.columnType)) {
    case "term":
      return "{name}";
    case "date":
      return "{from to}";
    case "bool":
    case "enum":
      return "";
    case "other":
      throw new Error(
        `Column ${leaf.id} of type ${leaf.columnType} cannot be a cube dimension`
      );
  }
}

function insertAxis(
  top: ISelectionNode,
  axis: IPivotAxis,
  parents: ICubeParent[]
) {
  const { leaf } = splitLeaf(axis.columns);
  const tail = leafTail(leaf);
  let node = top;
  axis.columns.forEach((column, depth) => {
    const child = node.children.get(column.id) ?? newNode();
    node.children.set(column.id, child);
    if (depth === axis.columns.length - 1) {
      child.tail = tail;
      return;
    }
    if (isListColumn(column)) {
      const rest = axis.columns.slice(depth + 1);
      const shown = orFilters(axis.shown.map((id) => groupFilter(rest, id)));
      [shown, ...parentNodeFilters(axis.columns, depth, parents)].forEach(
        (nodeFilter) => {
          if (nodeFilter) {
            child.filters.set(JSON.stringify(nodeFilter), nodeFilter);
          }
        }
      );
    }
    node = child;
  });
}

function renderChildren(node: ISelectionNode): string {
  return [...node.children]
    .map(([id, child]) => {
      if (child.tail !== null) return `${id}${child.tail}`;
      const filter = andFilters(...child.filters.values());
      const args = filter ? `(filter:${toGraphqlLiteral(filter)})` : "";
      return `${id}${args}{_count ${renderChildren(child)}}`;
    })
    .join(" ");
}

export function cubeRows(response: unknown, rootTableId: string): ICubeRow[] {
  const rows =
    typeof response === "object" && response !== null
      ? Reflect.get(response, `${rootTableId}_cube`)
      : undefined;
  if (!Array.isArray(rows)) {
    throw new Error(
      `The answer holds no ${rootTableId}_cube list. Open Show query to see it.`
    );
  }
  return rows;
}

export function buildAxis(
  columns: IColumn[],
  pages: ICubeRow[][],
  total: number,
  withValue: number | null
): IAxisGroup[] {
  const rows = pages.flat();
  const lastStart = rows.length - (pages[pages.length - 1]?.length ?? 0);
  const { groups, idByKey } = mapGroups(
    rows,
    columns.map((column) => column.id)
  );
  const shown: IAxisGroup[] = groups.map((group, i) => ({
    key: group.key,
    label: group.label,
    id: idByKey.get(group.key) ?? null,
    kind: "group",
    count: group.count ?? 0,
    hidden: i < lastStart,
  }));
  if (withValue === null) return shown;
  const none = computeNone(total, withValue);
  const rest =
    computeRest(
      "split",
      total,
      shown.map((group) => group.count),
      none
    ) ?? 0;
  const taken = new Set(shown.map((group) => group.key));
  const extra = (
    name: string,
    kind: "rest" | "none",
    count: number,
    hidden: boolean
  ) => {
    let key = name;
    for (let n = 2; taken.has(key); n++) key = `${name} (${n})`;
    taken.add(key);
    return count > 0
      ? [
          {
            key,
            label: key,
            id: null,
            kind,
            count,
            hidden,
          } satisfies IAxisGroup,
        ]
      : [];
  };
  return [
    ...shown,
    ...extra("rest", "rest", rest, false),
    ...extra("none", "none", none, pages.length > 1),
  ];
}

export function nodePaths(
  rows: IColumn[],
  columns: IColumn[] | undefined
): INodePath[] {
  const found = new Map<string, INodePath>();
  [rows, columns ?? []].forEach((axis) => {
    axis.slice(0, -1).forEach((column, depth) => {
      const path = axis.slice(0, depth + 1).map((step) => step.id);
      found.set(path.join("/"), {
        path,
        label: tableLabel(column.refTableId ?? column.id),
      });
    });
  });
  return [...found.values()];
}

export function tableLabel(tableId: string): string {
  return tableId.replace(/([a-z])([A-Z])/g, "$1 $2").toLowerCase();
}

function idAt(row: ICubeRow, path: string[]): string | null {
  return [...mapGroups([row], path).idByKey.values()][0] ?? null;
}

export function readCells(
  cubeRowList: ICubeRow[],
  rows: IColumn[],
  columns: IColumn[] | undefined,
  nodes: INodePath[]
): Map<string, ICell> {
  const rowPath = rows.map((column) => column.id);
  const columnPath = columns?.map((column) => column.id);
  return new Map(
    cubeRowList.map((row) => {
      const columnId = columnPath ? idAt(row, columnPath) : ALL_COLUMN.id;
      const parts = nodes.map(({ path }) => {
        const count = readDimensionValue(row, [...path, "_count"]);
        return typeof count === "number" ? count : 0;
      });
      return [
        JSON.stringify([idAt(row, rowPath), columnId]),
        { root: row._count ?? 0, parts },
      ];
    })
  );
}

export function withLevelCounts(
  top: IAxisGroup[],
  cubeRowList: ICubeRow[],
  columns: IColumn[],
  total: number
): IAxisGroup[] {
  const path = columns.map((column) => column.id);
  const counts = new Map(
    cubeRowList.map((row) => [JSON.stringify(idAt(row, path)), row._count ?? 0])
  );
  const real = top.map((group) =>
    group.kind === "rest"
      ? group
      : { ...group, count: counts.get(JSON.stringify(group.id)) ?? 0 }
  );
  const taken = real.reduce(
    (sum, group) => sum + (group.kind === "rest" ? 0 : group.count),
    0
  );
  return real.map((group) =>
    group.kind === "rest" ? { ...group, count: total - taken } : group
  );
}

export function cellKey(row: IAxisGroup, column: IAxisGroup): string {
  return JSON.stringify([row.key, column.key]);
}

export function completeCells(
  rows: IAxisGroup[],
  columns: IAxisGroup[],
  known: Map<string, ICell>
): Map<string, ICell> {
  const cells = new Map<string, ICell>();
  const root = (row: IAxisGroup, column: IAxisGroup) =>
    cells.get(cellKey(row, column))?.root ?? 0;
  const set = (row: IAxisGroup, column: IAxisGroup, value: number) => {
    if (value > 0) cells.set(cellKey(row, column), { root: value, parts: [] });
  };
  const realRows = rows.filter((row) => row.kind !== "rest");
  const realColumns = columns.filter((column) => column.kind !== "rest");
  for (const row of realRows) {
    for (const column of realColumns) {
      const cell = known.get(JSON.stringify([row.id, column.id]));
      if (cell) cells.set(cellKey(row, column), cell);
    }
  }
  const sum = (values: number[]) => values.reduce((a, b) => a + b, 0);
  const restRow = rows.find((row) => row.kind === "rest");
  const restColumn = columns.find((column) => column.kind === "rest");
  if (restRow) {
    for (const column of realColumns) {
      const taken = sum(realRows.map((row) => root(row, column)));
      set(restRow, column, column.count - taken);
    }
  }
  if (restColumn) {
    for (const row of rows) {
      const taken = sum(realColumns.map((column) => root(row, column)));
      set(row, restColumn, row.count - taken);
    }
  }
  return cells;
}

export function formatCell(
  cell: ICell | undefined,
  rootLabel: string,
  nodes: INodePath[]
): string | null {
  if (!cell || cell.root === 0) return null;
  const extra = cell.parts.map((count, i) => `${count} ${nodes[i]?.label}`);
  return [`${cell.root} ${rootLabel}`, ...extra].join(" · ");
}
