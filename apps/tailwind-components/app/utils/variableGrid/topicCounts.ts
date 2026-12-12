import type { IGridVariable, ITopic } from "../../../types/variableGrid";
import { topicPath } from "./topicNavigation";

export function topicCounts(
  rows: IGridVariable[],
  topics: ITopic[]
): Map<string, number> {
  const known = new Set(topics.map((t) => t.name));
  const counts = new Map<string, number>();
  for (const row of rows) {
    const names = new Set<string>();
    for (const { name } of row.keywords ?? []) {
      if (known.has(name)) topicPath(name, topics).forEach((n) => names.add(n));
    }
    for (const name of names) counts.set(name, (counts.get(name) ?? 0) + 1);
  }
  return counts;
}

export function countLabel(count: number): string {
  return `${count} ${count === 1 ? "variable" : "variables"}`;
}
