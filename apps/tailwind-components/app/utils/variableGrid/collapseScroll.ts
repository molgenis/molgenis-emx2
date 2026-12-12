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
