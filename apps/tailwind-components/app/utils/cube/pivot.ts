import type { IColumn } from "../../../../metadata-utils/src/types";
import type { CubeOrder, ICubeRow } from "../../../types/cube";
import { isReal, sum, type IAxisGroup, type IRealGroup } from "./axis";
import { groupId, readDimensionValue } from "./dimension";
import {
  andFilters,
  groupFilter,
  hasListNode,
  hasValueFilter,
  orFilters,
  type CubeFilter,
} from "./filter";
import { leafKind, leafTail, splitLeaf } from "./leaf";
import {
  addPath,
  newSelection,
  orderBy,
  renderSelection,
  toGraphqlLiteral,
} from "./query";

export type IPivotAxis = { columns: IColumn[] } & (
  | { kind: "shown"; shown: (string | null)[] }
  | { kind: "groups" | "valued" }
);

export interface ICellQueryOptions {
  filter?: CubeFilter;
  order?: CubeOrder;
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
  zoom: boolean;
  control?: "more" | "back";
  open: boolean | null;
  cells: (string | null)[];
  total: string | null;
}

export interface IPivotLead {
  row: IPivotRow;
  kind: "label" | "total" | "control";
  rowSpan: number;
  colSpan: number;
}

export interface IPivotLine {
  key: string;
  lead: IPivotLead[];
  data: IPivotRow;
}

interface IPivotNode {
  row: IPivotRow;
  children: IPivotNode[];
}

export type HeaderTarget =
  | { kind: "level"; index: number }
  | { kind: "addLevel" }
  | { kind: "column" }
  | { kind: "addColumn" };

export const headerKey = (target: HeaderTarget) =>
  target.kind === "level" ? `level-${target.index}` : target.kind;

export interface IPivotTotals {
  cells: (string | null)[];
  total?: string | null;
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
  axes: IPivotAxis[],
  options: ICellQueryOptions = {}
): string {
  const years = (axis: IPivotAxis) =>
    leafKind(splitLeaf(axis.columns).leaf.columnType) === "date";
  const valueTest = (axis: IPivotAxis, depth: number) =>
    years(axis) ? undefined : hasValueFilter(axis.columns.slice(depth));
  const filter = andFilters(
    options.filter,
    ...axes.map((axis) =>
      axis.kind !== "shown"
        ? valueTest(axis, 0)
        : hasListNode(axis.columns)
        ? undefined
        : orFilters(axis.shown.map((id) => groupFilter(axis.columns, id)))
    )
  );
  const top = newSelection();
  for (const axis of axes) {
    addPath(
      top,
      axis.columns,
      axis.kind === "valued" ? null : leafTail(splitLeaf(axis.columns).leaf),
      (depth) => [
        axis.kind !== "shown"
          ? valueTest(axis, depth + 1)
          : orFilters(
              axis.shown
                .filter((id) => id !== null)
                .map((id) => groupFilter(axis.columns.slice(depth + 1), id))
            ),
      ]
    );
  }
  const last = axes[axes.length - 1];
  const sorted = options.order && last && !years(last) ? last : undefined;
  const args = [
    filter ? `filter:${toGraphqlLiteral(filter)}` : "",
    sorted ? `orderby:[${orderBy(sorted.columns, options.order)}]` : "",
  ].filter(Boolean);
  return `{${rootTableId}_cube${
    args.length ? `(${args.join(",")})` : ""
  }{_count ${renderSelection(top, true)}}}`;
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

export function readCells(
  cubeRowList: ICubeRow[],
  levels: IColumn[][],
  columns: IColumn[] | undefined,
  nodes: INodePath[]
): Map<string, Map<string, ICell>> {
  const rowPaths = levels.map((level) => level.map((column) => column.id));
  const columnPath = columns?.map((column) => column.id);
  const parents = new Map<string, Map<string, ICell>>();
  for (const row of cubeRowList) {
    const ids = rowPaths.map((path) => groupId(row, path));
    const columnId = columnPath ? groupId(row, columnPath) : ALL_COLUMN.id;
    const unreadable =
      ids.some(
        (id, depth) => id === null && hasListNode(levels[depth] ?? [])
      ) ||
      (columnId === null && columns !== undefined && hasListNode(columns));
    if (unreadable) continue;
    const parts = nodes.map(({ path }) => {
      const count = readDimensionValue(row, [...path, "_count"]);
      return typeof count === "number" ? count : 0;
    });
    const parent = JSON.stringify(ids.slice(0, -1));
    const cells = parents.get(parent) ?? new Map<string, ICell>();
    cells.set(JSON.stringify([ids[ids.length - 1] ?? null, columnId]), {
      root: row._count ?? 0,
      parts,
    });
    parents.set(parent, cells);
  }
  return parents;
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

function nestRows(rows: IPivotRow[]): IPivotNode[] {
  const top: IPivotNode[] = [];
  const open: IPivotNode[] = [];
  for (const row of rows) {
    const node: IPivotNode = { row, children: [] };
    open.length = Math.min(open.length, row.depth);
    (open[row.depth - 1]?.children ?? top).push(node);
    open[row.depth] = node;
  }
  return top;
}

function linesOf(
  nodes: IPivotNode[],
  levels: number,
  depth: number,
  hideEmpty: boolean
): IPivotLine[] {
  const shown = (node: IPivotNode): boolean =>
    !hideEmpty ||
    !!node.row.control ||
    node.row.cells.some((cell) => cell !== null) ||
    node.children.some(shown);
  return nodes.filter(shown).flatMap(({ row, children }) => {
    const left = levels - depth;
    if (row.control) {
      const lead: IPivotLead = {
        row,
        kind: "control",
        rowSpan: 1,
        colSpan: left,
      };
      return [{ key: row.key, lead: [lead], data: row }];
    }
    if (row.open === null) {
      const lead: IPivotLead = {
        row,
        kind: "label",
        rowSpan: 1,
        colSpan: left,
      };
      return [{ key: row.key, lead: [lead], data: row }];
    }
    const below = linesOf(children, levels, depth + 1, hideEmpty);
    const total: IPivotLine = {
      key: `${row.key}-total`,
      lead: [{ row, kind: "total", rowSpan: 1, colSpan: left - 1 }],
      data: row,
    };
    const block = [...below, total];
    const label: IPivotLead = {
      row,
      kind: "label",
      rowSpan: block.length,
      colSpan: 1,
    };
    const [first, ...others] = block;
    return first ? [{ ...first, lead: [label, ...first.lead] }, ...others] : [];
  });
}

export function layoutRows(
  rows: IPivotRow[],
  levels: number,
  hideEmpty: boolean
): IPivotLine[] {
  return linesOf(nestRows(rows), levels, 0, hideEmpty);
}
