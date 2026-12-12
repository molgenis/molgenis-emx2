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

function siblingsOf(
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
