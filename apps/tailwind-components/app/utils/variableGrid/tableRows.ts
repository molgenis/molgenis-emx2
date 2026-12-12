import type { IGridVariable, ITopic } from "../../../types/variableGrid";
import { OTHER_TOPIC, otherGroupName } from "./otherGroups";

export type TableRow =
  | { kind: "topic"; topic: string; depth: number; collapsed: boolean }
  | { kind: "header"; topic: string; set?: string; depth: number }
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

export { OTHER_TOPIC };

export function setCollapseKey(topic: string | undefined, set: string) {
  return JSON.stringify([topic ?? null, set]);
}

export function loneSetKey(
  topic: string,
  rows: IGridVariable[]
): string | undefined {
  const own = rows.filter((r) => r.keywords?.some((k) => k.name === topic));
  const sets = new Set(own.flatMap((r) => r.variableSet?.name ?? []));
  return sets.size === 1 && own.every((r) => r.variableSet !== undefined)
    ? setCollapseKey(topic, [...sets][0]!)
    : undefined;
}

export function tableRows(
  rows: IGridVariable[],
  topics: ITopic[],
  collapsedTopics: ReadonlySet<string>,
  collapsedSets: ReadonlySet<string>,
  topicHeaders = false,
  openSets?: ReadonlySet<string>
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
  const loose = rows.filter((r) => !r.keywords?.some((k) => known.has(k.name)));
  const otherGroup = known.has(OTHER_TOPIC);
  if (otherGroup) byTopic.set(OTHER_TOPIC, loose);
  for (const t of topics) {
    const parent = t.parent?.name;
    if (parent === undefined || t.name !== otherGroupName(parent)) continue;
    const own = byTopic.get(parent) ?? [];
    byTopic.set(
      parent,
      own.filter((r) => r.variableSet !== undefined)
    );
    byTopic.set(
      t.name,
      own.filter((r) => r.variableSet === undefined)
    );
  }
  const inTopic = (topic: string) => byTopic.get(topic) ?? [];

  function variablesOf(
    variables: IGridVariable[],
    topic: string | undefined,
    depth: number
  ): TableRow[] {
    const out: TableRow[] = [];
    const seenSets = new Set<string>();
    const headerBeforeBlock = () => {
      const previous = out.at(-1);
      if (!topicHeaders || topic === undefined) return;
      if (previous?.kind === "variable") return;
      out.push(
        previous?.kind === "set" && !previous.collapsed
          ? { kind: "header", topic, set: previous.set, depth: previous.depth }
          : { kind: "header", topic, depth: depth - 1 }
      );
    };
    for (const variable of variables) {
      const set = variable.variableSet?.name;
      if (set === undefined) {
        headerBeforeBlock();
        out.push({ kind: "variable", variable, topic, depth });
      } else if (!seenSets.has(set)) {
        seenSets.add(set);
        const key = setCollapseKey(topic, set);
        const collapsed = openSets
          ? !openSets.has(key)
          : collapsedSets.has(key);
        out.push({ kind: "set", set, topic, depth, collapsed });
        if (!collapsed) {
          for (const member of variables) {
            if (member.variableSet?.name === set) {
              headerBeforeBlock();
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
      : [heading, ...variablesOf(own, topic.name, depth + 1), ...children];
  }

  const roots = topics.filter((t) => !t.parent || !known.has(t.parent.name));
  return [
    ...roots.flatMap((t) => topicRows(t, 0)),
    ...(otherGroup ? [] : variablesOf(loose, undefined, 0)),
  ];
}
