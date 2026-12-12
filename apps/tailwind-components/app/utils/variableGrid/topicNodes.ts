import type { ITreeNode } from "../../../types/types";
import type { ITopic } from "../../../types/variableGrid";

export function topicsToTreeNodes(topics: ITopic[]): ITreeNode[] {
  const names = new Set(topics.map((t) => t.name));
  const nodeOf = (topic: ITopic): ITreeNode => ({
    name: topic.name,
    ...(topic.definition && { description: topic.definition }),
    ...(topic.ontologyTermURI && { uri: topic.ontologyTermURI }),
    children: topics.filter((t) => t.parent?.name === topic.name).map(nodeOf),
  });
  return topics
    .filter((t) => !t.parent || !names.has(t.parent.name))
    .map(nodeOf);
}
