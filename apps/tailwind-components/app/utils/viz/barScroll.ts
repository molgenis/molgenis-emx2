const MAX_BAR_ROW = 64;
const AXIS_ROOM = 50;

export function barsBox(natural: number, room: number, rows: number) {
  const scrolls = room > 0 && natural > room;
  if (scrolls) return { height: room, chart: natural, scrolls };
  const grown =
    room > 0
      ? Math.min(room, Math.max(natural, rows * MAX_BAR_ROW + AXIS_ROOM))
      : natural;
  return { height: grown, chart: grown, scrolls };
}

interface IStickyAxis {
  scrollTop: number;
  viewport: number;
  scale: number;
  topMargin: number;
  bottomMargin: number;
  baseline: number;
}

export function stickyBaseline({
  scrollTop,
  viewport,
  scale,
  topMargin,
  bottomMargin,
  baseline,
}: IStickyAxis): number {
  const visibleBottom = (scrollTop + viewport) / scale;
  return Math.min(baseline, visibleBottom - topMargin - bottomMargin);
}

export function snapToRows(line: number, rowEnds: number[]): number {
  return Math.max(0, ...rowEnds.filter((end) => end <= line));
}
