import type { IColumn } from "../../../../metadata-utils/src/types";
import type { CubeOrder } from "../../../types/cube";
import type { AskCube } from "../../composables/useCubeLoad";
import {
  canSelect,
  cubeCount,
  cubeRows,
  isReal,
  planAxis,
  readLevel,
  type IAxis,
  type IAxisGroup,
  type ILevelParent,
  type IRealGroup,
  type PageCache,
} from "./axis";
import { chooseChart, classifyPath } from "./dimension";
import type { CubeFilter } from "./filter";
import {
  ALL_COLUMN,
  buildCellQuery,
  cellKey,
  completeCells,
  nodePaths,
  readCells,
  type ICell,
  type INodePath,
} from "./pivot";
import { buildTotalQuery } from "./query";

export type At = (string | null)[];

export interface IBlock {
  at: At;
  axis: IAxis;
  rows: IAxisGroup[];
  columns: IAxisGroup[];
  cells: Map<string, ICell>;
  nodes: INodePath[];
}

export interface IPivotData {
  total: number;
  overlaps: boolean;
  columns: IAxis | null;
  blocks: Map<string, IBlock>;
}

export interface IPivotSpec {
  root: string;
  levels: IColumn[][];
  columns?: IColumn[];
  filter?: CubeFilter;
  order: CubeOrder;
  offsets: Record<string, number>;
  columnOffset: number;
}

interface IParent extends ILevelParent {
  row?: IRealGroup;
  block?: IBlock;
}

export const atKey = (at: At) => JSON.stringify(at);

export async function loadPivot(
  ask: AskCube,
  spec: IPivotSpec,
  cache: PageCache
): Promise<IPivotData> {
  const { root, levels, columns, filter, order } = spec;
  const readAxis = async (axisColumns: IColumn[], offset: number) => {
    const plan = planAxis(
      { root, columns: axisColumns, filter, order },
      offset,
      cache
    );
    return plan.read(await ask(plan.queries));
  };

  const axesAbove = (depth: number, parents: IParent[]) =>
    levels.slice(0, depth).map((columns, d) => ({
      kind: "shown" as const,
      columns,
      shown: [...new Set(parents.map((parent) => parent.at[d] ?? null))],
    }));

  async function readLevelAxes(depth: number, parents: IParent[]) {
    const level = levels[depth] ?? [];
    const above = axesAbove(depth, parents);
    const needsValued =
      classifyPath(level) === "overlap" &&
      chooseChart(level, order) !== "valueBars";
    const answer = await ask({
      pairs: buildCellQuery(
        root,
        [...above, { kind: "groups", columns: level }],
        {
          filter,
          order,
        }
      ),
      ...(needsValued
        ? {
            valued: buildCellQuery(
              root,
              [...above, { kind: "valued", columns: level }],
              { filter }
            ),
          }
        : {}),
    });
    return readLevel(
      {
        columns: level,
        above: levels.slice(0, depth),
        order,
        offsets: spec.offsets,
      },
      parents,
      cubeRows(answer.pairs, root),
      needsValued ? cubeRows(answer.valued, root) : []
    );
  }

  const [total, columnAxis] = await Promise.all([
    ask({ total: buildTotalQuery(root, filter) }).then((answer) =>
      cubeCount(answer.total, root)
    ),
    columns ? readAxis(columns, spec.columnOffset) : null,
  ]);
  const topColumns = columnAxis
    ? columnAxis.groups
    : [{ ...ALL_COLUMN, count: total }];
  const shownColumns = topColumns.filter(isReal).map((group) => group.id);
  const blocks = new Map<string, IBlock>();
  let parents: IParent[] = [{ at: [], count: total }];

  for (const [depth, level] of levels.entries()) {
    const axes =
      depth === 0
        ? new Map([
            [atKey([]), await readAxis(level, spec.offsets[atKey([])] ?? 0)],
          ])
        : await readLevelAxes(depth, parents);
    const nodes = nodePaths(level, columns);
    const shownRows = [
      ...new Set(
        [...axes.values()].flatMap((axis) =>
          axis.groups.filter(isReal).map((group) => group.id)
        )
      ),
    ];
    const known =
      shownRows.length === 0 || shownColumns.length === 0
        ? new Map<string, Map<string, ICell>>()
        : readCells(
            cubeRows(
              (
                await ask({
                  cells: buildCellQuery(
                    root,
                    [
                      ...axesAbove(depth, parents),
                      { kind: "shown", columns: level, shown: shownRows },
                      ...(columns
                        ? [
                            {
                              kind: "shown" as const,
                              columns,
                              shown: shownColumns,
                            },
                          ]
                        : []),
                    ],
                    { filter }
                  ),
                })
              ).cells,
              root
            ),
            levels.slice(0, depth + 1),
            columns,
            nodes
          );
    const next: IParent[] = [];
    for (const parent of parents) {
      const axis = axes.get(atKey(parent.at));
      if (!axis) continue;
      const parentCell = (column: IAxisGroup) =>
        parent.row
          ? parent.block?.cells.get(cellKey(parent.row, column))?.root ?? 0
          : 0;
      const blockColumns = parent.row
        ? topColumns.map((column) =>
            isReal(column) ? { ...column, count: parentCell(column) } : column
          )
        : topColumns;
      const block: IBlock = {
        at: parent.at,
        axis,
        rows: axis.groups,
        columns: blockColumns,
        nodes,
        cells: completeCells(
          axis.groups,
          blockColumns,
          known.get(atKey(parent.at)) ?? new Map()
        ),
      };
      blocks.set(atKey(parent.at), block);
      for (const row of axis.groups) {
        if (isReal(row) && !row.hidden && canSelect(row)) {
          next.push({
            at: [...parent.at, row.id],
            count: row.count,
            row,
            block,
          });
        }
      }
    }
    parents = next;
  }
  return {
    total,
    overlaps: [...levels, ...(columns ? [columns] : [])].some(
      (path) => classifyPath(path) === "overlap"
    ),
    columns: columnAxis,
    blocks,
  };
}
