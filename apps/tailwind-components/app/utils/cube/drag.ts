export interface IPanelRect {
  id: string;
  left: number;
  top: number;
  width: number;
  height: number;
}

export interface IDropTarget {
  index: number;
  left: number;
  top: number;
}

interface IBox {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

const FULL_ROW = 0.75;

const inside = (rect: IPanelRect, x: number, y: number) =>
  x >= rect.left &&
  x <= rect.left + rect.width &&
  y >= rect.top &&
  y <= rect.top + rect.height;

export function dropTarget(
  rects: IPanelRect[],
  draggedId: string,
  x: number,
  y: number,
  grid: IBox,
  gap: number
): IDropTarget | null {
  if (x < grid.left || x > grid.right || y < grid.top || y > grid.bottom) {
    return null;
  }
  const dragged = rects.find((rect) => rect.id === draggedId);
  const rest = rects.filter((rect) => rect.id !== draggedId);
  const hit = rects.find((rect) => inside(rect, x, y));
  if (hit && hit.id === draggedId) {
    return { index: rects.indexOf(hit), left: hit.left, top: hit.top };
  }
  const index = hit
    ? rest.indexOf(hit) + (isAfter(hit, x, y, grid) ? 1 : 0)
    : indexInGap(rest, x, y);
  const next = rest[index];
  if (next) return { index, left: next.left, top: next.top };
  const bottom = Math.max(...rest.map((rect) => rect.top + rect.height));
  return {
    index,
    left: grid.left,
    top: Number.isFinite(bottom) ? bottom + gap : dragged?.top ?? grid.top,
  };
}

function isAfter(rect: IPanelRect, x: number, y: number, grid: IBox) {
  const stacked = rect.width >= (grid.right - grid.left) * FULL_ROW;
  return stacked
    ? y > rect.top + rect.height / 2
    : x > rect.left + rect.width / 2;
}

function indexInGap(rest: IPanelRect[], x: number, y: number) {
  const later = rest
    .filter(
      (rect) => rect.top > y || (y <= rect.top + rect.height && rect.left > x)
    )
    .sort((a, b) => a.top - b.top || a.left - b.left)[0];
  return later ? rest.indexOf(later) : rest.length;
}
