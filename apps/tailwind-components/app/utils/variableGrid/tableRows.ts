import type { IGridVariable, ITopic } from "../../../types/variableGrid";

export type TableRow =
  | { kind: "topic"; topic: string; depth: number; collapsed: boolean }
  | { kind: "header"; topic: string; depth: number }
  | {
      kind: "set";
      set: string;
      topic?: string;
      depth: number;
      collapsed: boolean;
    }
  | {
      kind: "variable";
      variable: IGridVariable;
      topic?: string;
      depth: number;
    };

export function setCollapseKey(topic: string | undefined, set: string) {
  return JSON.stringify([topic ?? null, set]);
}

export function tableRows(
  rows: IGridVariable[],
  topics: ITopic[],
  collapsedTopics: ReadonlySet<string>,
  collapsedSets: ReadonlySet<string>,
  topicHeaders = false
): TableRow[] {
  const known = new Set(topics.map((t) => t.name));
  const byTopic = new Map<string, IGridVariable[]>();
  for (const r of rows) {
    for (const name of new Set(r.keywords?.map((k) => k.name))) {
      const list = byTopic.get(name) ?? [];
      list.push(r);
      byTopic.set(name, list);
    }
  }
  const inTopic = (topic: string) => byTopic.get(topic) ?? [];

  function variablesOf(
    variables: IGridVariable[],
    topic: string | undefined,
    depth: number
  ): TableRow[] {
    const out: TableRow[] = [];
    const seenSets = new Set<string>();
    for (const variable of variables) {
      const set = variable.variableSet?.name;
      if (set === undefined) {
        out.push({ kind: "variable", variable, topic, depth });
      } else if (!seenSets.has(set)) {
        seenSets.add(set);
        const collapsed = collapsedSets.has(setCollapseKey(topic, set));
        out.push({ kind: "set", set, topic, depth, collapsed });
        if (!collapsed) {
          for (const member of variables) {
            if (member.variableSet?.name === set) {
              out.push({
                kind: "variable",
                variable: member,
                topic,
                depth: depth + 1,
              });
            }
          }
        }
      }
    }
    return out;
  }

  function topicRows(topic: ITopic, depth: number): TableRow[] {
    const children = topics
      .filter((t) => t.parent?.name === topic.name)
      .flatMap((t) => topicRows(t, depth + 1));
    const own = inTopic(topic.name);
    if (own.length === 0 && children.length === 0) return [];
    const collapsed = collapsedTopics.has(topic.name);
    const heading: TableRow = {
      kind: "topic",
      topic: topic.name,
      depth,
      collapsed,
    };
    return collapsed
      ? [heading]
      : [
          heading,
          ...(topicHeaders
            ? [{ kind: "header" as const, topic: topic.name, depth }]
            : []),
          ...variablesOf(own, topic.name, depth + 1),
          ...children,
        ];
  }

  const roots = topics.filter((t) => !t.parent || !known.has(t.parent.name));
  const loose = rows.filter((r) => !r.keywords?.some((k) => known.has(k.name)));
  return [
    ...roots.flatMap((t) => topicRows(t, 0)),
    ...variablesOf(loose, undefined, 0),
  ];
}

export function flatVariableRows(
  rows: IGridVariable[],
  topics: ITopic[]
): TableRow[] {
  const known = new Set(topics.map((t) => t.name));
  const order = new Map<string, number>();
  const visit = (topic: ITopic) => {
    order.set(topic.name, order.size);
    topics.filter((t) => t.parent?.name === topic.name).forEach(visit);
  };
  topics.filter((t) => !t.parent || !known.has(t.parent.name)).forEach(visit);
  const placed = rows.map((variable) => {
    const names = (variable.keywords ?? [])
      .map((k) => k.name)
      .filter((name) => order.has(name))
      .sort((a, b) => order.get(a)! - order.get(b)!);
    return { variable, topic: names[0] };
  });
  const rank = (topic: string | undefined) =>
    topic === undefined ? Infinity : order.get(topic)!;
  return placed
    .map((entry, index) => ({ ...entry, index }))
    .sort((a, b) => rank(a.topic) - rank(b.topic) || a.index - b.index)
    .map(({ variable, topic }) => ({
      kind: "variable" as const,
      variable,
      topic,
      depth: 0,
    }));
}
