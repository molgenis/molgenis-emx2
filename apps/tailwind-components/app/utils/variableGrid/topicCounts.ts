import type { IGridVariable, ITopic } from "../../../types/variableGrid";
import { OTHER_TOPIC, otherGroupName } from "./otherGroups";
import { topicPath } from "./topicNavigation";

export function rowsByTopic(
  rows: IGridVariable[],
  topics: ITopic[]
): Map<string, IGridVariable[]> {
  const known = new Set(topics.map((t) => t.name));
  const byTopic = new Map<string, IGridVariable[]>();
  for (const row of rows) {
    const names = new Set<string>();
    for (const { name } of row.keywords ?? []) {
      if (!known.has(name)) continue;
      topicPath(name, topics).forEach((n) => names.add(n));
      const group = otherGroupName(name);
      if (known.has(group)) names.add(group);
    }
    if (names.size === 0 && known.has(OTHER_TOPIC)) names.add(OTHER_TOPIC);
    for (const name of names) {
      const list = byTopic.get(name);
      if (list) list.push(row);
      else byTopic.set(name, [row]);
    }
  }
  return byTopic;
}

export function topicCounts(
  rows: IGridVariable[],
  topics: ITopic[]
): Map<string, number> {
  return new Map(
    [...rowsByTopic(rows, topics)].map(([name, list]) => [name, list.length])
  );
}

const NUMBER = new Intl.NumberFormat("en-US");
export const formatNumber = (n: number): string => NUMBER.format(n);

export function countLabel(count: number): string {
  return `${formatNumber(count)} ${count === 1 ? "variable" : "variables"}`;
}
