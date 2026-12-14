import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubeRow } from "../../../types/cube";
import { isReal, type IAxisGroup, type IRealGroup } from "./axis";
import { groupId, readDimensionValue } from "./dimension";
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
import { leafTail, splitLeaf } from "./leaf";
import {
  addPath,
  newSelection,
  renderSelection,
  toGraphqlLiteral,
} from "./query";

export interface IPivotAxis {
  columns: IColumn[];
  shown: (string | null)[];
}

export interface ICellQueryOptions {
  filter?: CubeFilter;
  parents?: ICubeParent[];
}

export interface ICell {
  root: number;
  parts: number[];
}

export interface IPivotColumn {
  key: string;
  label: string;
  hint?: string;
  selectable: boolean;
  selected: boolean;
  zoom: boolean;
}

export interface IPivotRow {
  key: string;
  label: string;
  hint?: string;
  depth: number;
  selectable: boolean;
  selected: boolean;
  canExpand: boolean;
  zoom: boolean;
  control?: "more" | "back";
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

export const ALL_COLUMN: IRealGroup = {
  key: "all",
  label: "Count",
  id: "all",
  kind: "group",
  count: 0,
  hidden: false,
};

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
  const top = newSelection();
  for (const axis of axes) {
    addPath(
      top,
      axis.columns,
      leafTail(splitLeaf(axis.columns).leaf),
      (depth) => [
        orFilters(
          axis.shown
            .filter((id) => id !== null)
            .map((id) => groupFilter(axis.columns.slice(depth + 1), id))
        ),
        ...parentNodeFilters(axis.columns, depth, parents),
      ]
    );
  }
  const args = filter ? `(filter:${toGraphqlLiteral(filter)})` : "";
  return `{${rootTableId}_cube${args}{_count ${renderSelection(top, true)}}}`;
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

const sum = (counts: number[]) => counts.reduce((a, b) => a + b, 0);

export function readCells(
  cubeRowList: ICubeRow[],
  rows: IColumn[],
  columns: IColumn[] | undefined,
  nodes: INodePath[]
): Map<string, ICell> {
  const rowPath = rows.map((column) => column.id);
  const columnPath = columns?.map((column) => column.id);
  const entries: [string, ICell][] = [];
  for (const row of cubeRowList) {
    const rowId = groupId(row, rowPath);
    const columnId = columnPath ? groupId(row, columnPath) : ALL_COLUMN.id;
    const unreadable =
      (rowId === null && hasListNode(rows)) ||
      (columnId === null && columns !== undefined && hasListNode(columns));
    if (unreadable) continue;
    const parts = nodes.map(({ path }) => {
      const count = readDimensionValue(row, [...path, "_count"]);
      return typeof count === "number" ? count : 0;
    });
    entries.push([
      JSON.stringify([rowId, columnId]),
      { root: row._count ?? 0, parts },
    ]);
  }
  return new Map(entries);
}

export function withLevelCounts(
  top: IAxisGroup[],
  cubeRowList: ICubeRow[],
  columns: IColumn[],
  total: number
): IAxisGroup[] {
  const path = columns.map((column) => column.id);
  const counts = new Map(
    cubeRowList.flatMap((row) => {
      const id = groupId(row, path);
      return id === null && hasListNode(columns)
        ? []
        : [[JSON.stringify(id), row._count ?? 0] as const];
    })
  );
  const real = top.map((group) =>
    isReal(group)
      ? { ...group, count: counts.get(JSON.stringify(group.id)) ?? 0 }
      : group
  );
  const taken = sum(real.filter(isReal).map((group) => group.count));
  return real.map((group) =>
    isReal(group) ? group : { ...group, count: total - taken }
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
  const realRows = rows.filter(isReal);
  const realColumns = columns.filter(isReal);
  for (const row of realRows) {
    for (const column of realColumns) {
      const cell = known.get(JSON.stringify([row.id, column.id]));
      if (cell) cells.set(cellKey(row, column), cell);
    }
  }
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

export function sumRoots(
  cells: Map<string, ICell>,
  rows: IAxisGroup[],
  columns: IAxisGroup[]
): number {
  return sum(
    rows.flatMap((row) =>
      columns.map((column) => cells.get(cellKey(row, column))?.root ?? 0)
    )
  );
}

const singular = (label: string) =>
  label.replace(/ies$/, "y").replace(/([^s])s$/, "$1");

export const counted = (count: number, label: string) =>
  `${count} ${count === 1 ? singular(label) : label}`;

export function formatCell(
  cell: ICell | undefined,
  rootLabel: string,
  nodes: INodePath[]
): string | null {
  if (!cell || cell.root === 0) return null;
  return [
    counted(cell.root, rootLabel),
    ...cell.parts.map((count, i) => counted(count, nodes[i]?.label ?? "")),
  ].join(" · ");
}
