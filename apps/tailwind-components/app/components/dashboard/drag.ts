import type { GridSpec, IDashboardLayout } from "../../../types/dashboard";
import { layoutSize } from "./resize";

export interface IPackItem {
  id: string;
  layout: IDashboardLayout;
}

export interface IDropTarget {
  index: number;
  left: number;
  top: number;
  width: number;
  height: number;
}

export function packPanels(items: IPackItem[], columns: number) {
  const taken = new Set<string>();
  const free = (column: number, row: number, width: number, height: number) => {
    for (let r = row; r < row + height; r++) {
      for (let c = column; c < column + width; c++) {
        if (taken.has(`${c},${r}`)) return false;
      }
    }
    return true;
  };
  const placed: Record<string, { column: number; row: number }> = {};
  for (const { id, layout } of items) {
    const width = Math.min(layout.width, columns);
    let row = 0;
    let column = 0;
    while (!free(column, row, width, layout.height)) {
      column += 1;
      if (column + width > columns) {
        column = 0;
        row += 1;
      }
    }
    for (let r = row; r < row + layout.height; r++) {
      for (let c = column; c < column + width; c++) taken.add(`${c},${r}`);
    }
    placed[id] = { column, row };
  }
  return placed;
}

export function dropTarget(
  items: IPackItem[],
  draggedId: string,
  x: number,
  y: number,
  spec: GridSpec,
  grid: { width: number; height: number }
): IDropTarget | null {
  const dragged = items.find((entry) => entry.id === draggedId);
  if (!dragged || x < 0 || y < 0 || x > grid.width || y > grid.height) {
    return null;
  }
  const rest = items.filter((entry) => entry.id !== draggedId);
  const size = layoutSize(dragged.layout, spec);
  const candidates = Array.from({ length: rest.length + 1 }, (_, index) => {
    const order = [...rest.slice(0, index), dragged, ...rest.slice(index)];
    const spot = packPanels(order, spec.columns)[draggedId]!;
    const left = spot.column * (spec.columnWidth + spec.gap);
    const top = spot.row * (spec.rowHeight + spec.gap);
    const dx = Math.max(left - x, 0, x - (left + size.width));
    const dy = Math.max(top - y, 0, y - (top + size.height));
    const centre = Math.hypot(
      x - (left + size.width / 2),
      y - (top + size.height / 2)
    );
    const score = dx === 0 && dy === 0 ? centre : 1e6 + Math.hypot(dx, dy);
    return { index, left, top, ...size, score };
  });
  const last = candidates[candidates.length - 1]!;
  const packed = packPanels([...rest, dragged], spec.columns);
  const contentBottom = Math.max(
    ...[...rest, dragged].map(
      ({ id, layout }) =>
        packed[id]!.row * (spec.rowHeight + spec.gap) +
        layoutSize(layout, spec).height
    )
  );
  const inside = candidates.some((entry) => entry.score < 1e6);
  const best =
    !inside && y > contentBottom
      ? last
      : candidates.reduce((a, b) => (b.score <= a.score ? b : a));
  const { score: _score, ...target } = best;
  return target;
}

const CUE_GAP = 16;
const CUE_WIDTH = 320;
const CUE_HEIGHT = 96;

export function cuePlacement(
  pointer: { x: number; y: number },
  viewport: { width: number; height: number }
): Record<string, string> {
  const fitsRight = pointer.x + CUE_GAP + CUE_WIDTH <= viewport.width;
  const fitsBelow = pointer.y + CUE_GAP + CUE_HEIGHT <= viewport.height;
  return {
    ...(fitsRight
      ? { left: `${pointer.x + CUE_GAP}px` }
      : { right: `${viewport.width - pointer.x + CUE_GAP}px` }),
    ...(fitsBelow
      ? { top: `${pointer.y + CUE_GAP}px` }
      : { bottom: `${viewport.height - pointer.y + CUE_GAP}px` }),
  };
}
