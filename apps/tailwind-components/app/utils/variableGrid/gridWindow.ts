export const ROW_HEIGHT = 48;
const OVERSCAN = 8;

export function windowOf(scrollTop: number, viewport: number, count: number) {
  return {
    start: Math.max(0, Math.floor(scrollTop / ROW_HEIGHT) - OVERSCAN),
    end: Math.min(
      count,
      Math.ceil((scrollTop + viewport) / ROW_HEIGHT) + OVERSCAN
    ),
  };
}

export function scrollTopFor(
  row: number,
  scrollTop: number,
  viewport: number,
  headerHeight: number
): number {
  const top = row * ROW_HEIGHT;
  if (top < scrollTop) return top;
  const room = viewport - headerHeight;
  if (top + ROW_HEIGHT > scrollTop + room) {
    return Math.max(0, top + ROW_HEIGHT - room);
  }
  return scrollTop;
}
