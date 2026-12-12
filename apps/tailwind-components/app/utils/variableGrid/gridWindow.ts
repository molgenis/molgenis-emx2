import type { ITopic } from "../../../types/variableGrid";
import type { TableRow } from "./tableRows";

export const ROW_HEIGHT = 48;
export const BAND_HEIGHT = 32;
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

function topicPath(topic: string, topics: ITopic[]): string {
  const names = [topic];
  let parent = topics.find((t) => t.name === topic)?.parent?.name;
  while (parent && !names.includes(parent)) {
    names.unshift(parent);
    parent = topics.find((t) => t.name === parent)?.parent?.name;
  }
  return names.join(" › ");
}

export function bandLabel(row: TableRow | undefined, topics: ITopic[]): string {
  if (!row || row.topic === undefined) return "";
  const path = topicPath(row.topic, topics);
  const set =
    row.kind === "set"
      ? row.set
      : row.kind === "variable"
      ? row.variable.variableSet?.name
      : undefined;
  return set ? `${path} · ${set}` : path;
}
