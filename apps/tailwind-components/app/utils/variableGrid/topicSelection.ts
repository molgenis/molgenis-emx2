import type { CheckState, ITopic } from "../../../types/variableGrid";
import { topicWithDescendants } from "./topicTree";

function ancestorsOf(topic: string, topics: ITopic[]): string[] {
  const parentOf = new Map(topics.map((t) => [t.name, t.parent?.name]));
  const ancestors: string[] = [];
  for (
    let parent = parentOf.get(topic);
    parent !== undefined && !ancestors.includes(parent);
    parent = parentOf.get(parent)
  ) {
    ancestors.push(parent);
  }
  return ancestors;
}

export function topicCheckState(
  selected: string[],
  topic: string,
  topics: ITopic[]
): CheckState {
  const covering = [topic, ...ancestorsOf(topic, topics)];
  if (covering.some((t) => selected.includes(t))) return "checked";
  const below = topicWithDescendants(topic, topics);
  return selected.some((t) => below.has(t)) ? "indeterminate" : "unchecked";
}

export function toggleTopic(
  selected: string[],
  topic: string,
  topics: ITopic[]
): string[] {
  const state = topicCheckState(selected, topic, topics);
  if (state === "checked") {
    return selected.includes(topic)
      ? selected.filter((t) => t !== topic)
      : selected;
  }
  const below = topicWithDescendants(topic, topics);
  return [...selected.filter((t) => !below.has(t)), topic];
}
