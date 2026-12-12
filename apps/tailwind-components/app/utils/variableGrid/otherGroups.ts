import type { IGridVariable, ITopic } from "../../../types/variableGrid";
import { topicPath } from "./topicNavigation";

export const OTHER_TOPIC = "Other variables";
const SEPARATOR = " › ";

export function otherGroupName(parent: string): string {
  return `${parent}${SEPARATOR}${OTHER_TOPIC}`;
}

export function topicLabel(name: string): string {
  return name.endsWith(`${SEPARATOR}${OTHER_TOPIC}`) ? OTHER_TOPIC : name;
}

export function otherGroups(
  tree: ITopic[],
  variables: IGridVariable[]
): ITopic[] {
  const known = new Set(tree.map((t) => t.name));
  const loose = new Set<string>();
  const subItems = new Set<string>();
  for (const variable of variables) {
    const set = variable.variableSet?.name;
    for (const { name } of variable.keywords ?? []) {
      if (!known.has(name)) continue;
      if (set === undefined) loose.add(name);
      else subItems.add(name);
      for (const ancestor of topicPath(name, tree)) {
        if (ancestor !== name) subItems.add(ancestor);
      }
    }
  }
  return tree
    .filter((t) => loose.has(t.name) && subItems.has(t.name))
    .map((t) => ({ name: otherGroupName(t.name), parent: { name: t.name } }));
}
