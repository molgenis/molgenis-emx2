import type { GridSpec, IDashboardLayout } from "../../../types/dashboard";

const WIDTHS: IDashboardLayout["width"][] = [1, 2, 3];
const HEIGHTS: IDashboardLayout["height"][] = [1, 2, 3, 4];

const span = (cells: number, size: number, gap: number) =>
  cells * size + (cells - 1) * gap;

export function layoutSize(layout: IDashboardLayout, grid: GridSpec) {
  const columns = Math.min(layout.width, grid.columns);
  return {
    width: span(columns, grid.columnWidth, grid.gap),
    height: span(layout.height, grid.rowHeight, grid.gap),
  };
}

function nearest<T>(options: T[], target: number, size: (o: T) => number): T {
  const [first, ...rest] = options;
  if (first === undefined) throw new Error("Nothing to snap to");
  return rest.reduce(
    (best, option) =>
      Math.abs(size(option) - target) < Math.abs(size(best) - target)
        ? option
        : best,
    first
  );
}

export function snapLayout(
  start: IDashboardLayout,
  dx: number,
  dy: number,
  grid: GridSpec
): IDashboardLayout {
  const from = layoutSize(start, grid);
  const widths = WIDTHS.filter((width) => width <= grid.columns);
  return {
    width: nearest(widths, from.width + dx, (width) =>
      span(width, grid.columnWidth, grid.gap)
    ),
    height: nearest(HEIGHTS, from.height + dy, (height) =>
      span(height, grid.rowHeight, grid.gap)
    ),
  };
}
