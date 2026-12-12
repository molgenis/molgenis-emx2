import type { ITopic } from "../../../types/variableGrid";
import { rootOf, topicPath } from "./topicNavigation";

export interface ITopicOpen {
  main: string | null | undefined;
  collapsed: ReadonlySet<string>;
}

export const FRESH_TOPICS: ITopicOpen = {
  main: undefined,
  collapsed: new Set(),
};

export function resolveMain(
  state: ITopicOpen,
  defaultMain: string | undefined,
  available: ReadonlySet<string>
): string | undefined {
  if (state.main === null) return undefined;
  if (state.main === undefined || !available.has(state.main))
    return defaultMain;
  return state.main;
}

export function expandedTopics(
  state: ITopicOpen,
  defaultMain: string | undefined,
  topics: ITopic[],
  available: ReadonlySet<string>
): Set<string> {
  const main = resolveMain(state, defaultMain, available);
  if (main === undefined) return new Set();
  const open = topics
    .map((t) => t.name)
    .filter((name) => rootOf(name, topics) === main);
  return new Set(open.filter((name) => !state.collapsed.has(name)));
}

export function openTopicState(
  state: ITopicOpen,
  topic: string,
  topics: ITopic[],
  order: string[],
  defaultMain: string | undefined
): ITopicOpen {
  const main = rootOf(topic, topics);
  const current = state.main === undefined ? defaultMain : state.main;
  const collapsed = new Set(main === current ? state.collapsed : []);
  for (const name of topicPath(topic, topics)) collapsed.delete(name);
  const firstChild = order.find(
    (t) => topics.find((x) => x.name === t)?.parent?.name === topic
  );
  if (firstChild !== undefined) collapsed.delete(firstChild);
  return { main, collapsed };
}

export function toggleTopicState(
  state: ITopicOpen,
  topic: string,
  expanded: boolean,
  topics: ITopic[],
  order: string[],
  defaultMain: string | undefined
): ITopicOpen {
  const isMain = rootOf(topic, topics) === topic;
  if (!expanded)
    return openTopicState(state, topic, topics, order, defaultMain);
  if (isMain) return { main: null, collapsed: state.collapsed };
  const current = state.main === undefined ? defaultMain : state.main;
  return {
    main: current,
    collapsed: new Set([...state.collapsed, topic]),
  };
}

export function collapseAll(state: ITopicOpen, topics: ITopic[]): ITopicOpen {
  return {
    main: state.main,
    collapsed: new Set(
      topics.filter((t) => rootOf(t.name, topics) !== t.name).map((t) => t.name)
    ),
  };
}

export function expandAll(state: ITopicOpen): ITopicOpen {
  return { main: state.main, collapsed: new Set() };
}

export function searchExpanded(
  matches: ReadonlySet<string>,
  collapsed: ReadonlySet<string>
): Set<string> {
  return new Set([...matches].filter((name) => !collapsed.has(name)));
}

export function searchCollapseAll(
  matches: ReadonlySet<string>,
  topics: ITopic[]
): Set<string> {
  return new Set([...matches].filter((name) => rootOf(name, topics) !== name));
}
