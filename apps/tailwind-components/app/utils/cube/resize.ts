import type { GridSpec, ICubeLayout } from "../../../types/cube";

const WIDTHS: ICubeLayout["width"][] = [1, 2, 3];
const ROWS: Record<ICubeLayout["height"], number> = {
  quarter: 1,
  half: 2,
  full: 4,
};
const HEIGHTS: ICubeLayout["height"][] = ["quarter", "half", "full"];

const span = (cells: number, size: number, gap: number) =>
  cells * size + (cells - 1) * gap;

export function layoutSize(layout: ICubeLayout, grid: GridSpec) {
  const columns = Math.min(layout.width, grid.columns);
  return {
    width: span(columns, grid.columnWidth, grid.gap),
    height: span(ROWS[layout.height], grid.rowHeight, grid.gap),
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
  start: ICubeLayout,
  dx: number,
  dy: number,
  grid: GridSpec
): ICubeLayout {
  const from = layoutSize(start, grid);
  const widths = WIDTHS.filter((width) => width <= grid.columns);
  return {
    width: nearest(widths, from.width + dx, (width) =>
      span(width, grid.columnWidth, grid.gap)
    ),
    height: nearest(HEIGHTS, from.height + dy, (height) =>
      span(ROWS[height], grid.rowHeight, grid.gap)
    ),
  };
}
