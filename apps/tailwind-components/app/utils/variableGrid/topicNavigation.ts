import type { ITopic } from "../../../types/variableGrid";

const parentOf = (topic: string, topics: ITopic[]) =>
  topics.find((t) => t.name === topic)?.parent?.name;

export function rootOf(topic: string, topics: ITopic[]): string {
  let name = topic;
  const seen = new Set([name]);
  for (
    let parent = parentOf(name, topics);
    parent && !seen.has(parent);
    parent = parentOf(name, topics)
  ) {
    name = parent;
    seen.add(name);
  }
  return name;
}

export function subtopicsOf(main: string, topics: ITopic[]): string[] {
  const out: string[] = [];
  const visit = (name: string) => {
    for (const t of topics) {
      if (t.parent?.name === name) {
        out.push(t.name);
        visit(t.name);
      }
    }
  };
  visit(main);
  return out;
}

export function openedTopics(
  topics: ITopic[],
  main: string | undefined,
  searching: boolean
): Set<string> {
  if (searching) return new Set(topics.map((t) => t.name));
  return main === undefined
    ? new Set()
    : new Set([main, ...subtopicsOf(main, topics)]);
}

export function crumb(
  topic: string | undefined,
  topics: ITopic[]
): { main?: string; sub?: string } {
  if (topic === undefined) return {};
  const main = rootOf(topic, topics);
  return main === topic ? { main } : { main, sub: topic };
}

export function topicSteps(
  current: string | undefined,
  order: string[],
  topics: ITopic[]
): { nextSub?: string; nextMain?: string } {
  const at = current === undefined ? -1 : order.indexOf(current);
  const after = order.slice(at + 1);
  const main = current === undefined ? undefined : rootOf(current, topics);
  const nextSub = after.find(
    (t) => main !== undefined && rootOf(t, topics) === main
  );
  const nextMain = after.find(
    (t) => rootOf(t, topics) === t && (main === undefined || t !== main)
  );
  return {
    ...(nextSub !== undefined && { nextSub }),
    ...(nextMain !== undefined && { nextMain }),
  };
}

export function topicPath(topic: string, topics: ITopic[]): string[] {
  const path = [topic];
  for (
    let parent = parentOf(topic, topics);
    parent && !path.includes(parent);
    parent = parentOf(path[0]!, topics)
  ) {
    path.unshift(parent);
  }
  return path;
}

export function childrenOf(
  topic: string,
  topics: ITopic[],
  order: string[]
): string[] {
  return order.filter((t) => parentOf(t, topics) === topic);
}

export function siblingsOf(
  topic: string,
  topics: ITopic[],
  order: string[]
): string[] {
  const parent = parentOf(topic, topics);
  return order.filter((t) => parentOf(t, topics) === parent);
}

export function nextHeading(
  stack: string[],
  order: string[],
  topics: ITopic[]
): string | undefined {
  if (stack.length === 0) return order.find((t) => rootOf(t, topics) === t);
  for (let level = stack.length - 1; level >= 0; level--) {
    const siblings = siblingsOf(stack[level]!, topics, order);
    const next = siblings[siblings.indexOf(stack[level]!) + 1];
    if (next !== undefined) return next;
  }
  return undefined;
}

export function chooseTopics(
  last: string,
  topics: ITopic[],
  order: string[],
  expanded: ReadonlySet<string>
): string[] {
  const children = childrenOf(last, topics, order);
  return children.some((c) => expanded.has(c)) ? [] : children;
}
