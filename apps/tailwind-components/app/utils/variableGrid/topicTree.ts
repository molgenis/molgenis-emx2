import type { ITopic } from "../../../types/variableGrid";

export function topicWithDescendants(
  topic: string,
  topics: ITopic[]
): Set<string> {
  const covered = new Set([topic]);
  let grew = true;
  while (grew) {
    grew = false;
    for (const t of topics) {
      if (t.parent && covered.has(t.parent.name) && !covered.has(t.name)) {
        covered.add(t.name);
        grew = true;
      }
    }
  }
  return covered;
}
