const LINE_HEIGHT = 16;

export function clampScroll(wanted: number, max: number): number {
  return Math.max(0, Math.min(wanted, max));
}

export function wheelShift(event: {
  deltaX: number;
  deltaY: number;
  shiftKey: boolean;
  deltaMode: number;
}): number {
  const unit = event.deltaMode === 1 ? LINE_HEIGHT : 1;
  if (event.shiftKey && event.deltaX === 0) return event.deltaY * unit;
  return Math.abs(event.deltaX) > Math.abs(event.deltaY)
    ? event.deltaX * unit
    : 0;
}

export function revealScroll(
  cell: { left: number; right: number },
  area: { left: number; right: number },
  stickyWidth: number,
  current: number
): number {
  const left = area.left + stickyWidth;
  if (cell.left < left) return Math.max(0, current - (left - cell.left));
  if (cell.right > area.right) return current + (cell.right - area.right);
  return current;
}

export function collapseScrollTarget(input: {
  rows: number;
  heading: number;
  depth: number;
  scrollTop: number;
  viewport: number;
  rowHeight: number;
}): number {
  const { rows, heading, depth, scrollTop, viewport, rowHeight } = input;
  const stuck = heading * rowHeight < scrollTop + depth * rowHeight;
  const wanted = stuck ? (heading - depth) * rowHeight : scrollTop;
  const max = Math.max(0, rows * rowHeight - viewport);
  return Math.min(Math.max(0, wanted), max);
}
