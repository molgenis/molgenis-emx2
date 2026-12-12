import type { ITopic } from "../../../types/variableGrid";
import { rootOf, topicPath } from "./topicNavigation";

export interface ITopicOpen {
  main: string | null | undefined;
  opened: ReadonlySet<string>;
}

export const FRESH_TOPICS: ITopicOpen = {
  main: undefined,
  opened: new Set(),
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
  const open = new Set([main]);
  for (const name of state.opened) {
    if (rootOf(name, topics) === main) open.add(name);
  }
  return open;
}

function loneChild(
  topic: string,
  topics: ITopic[],
  order: string[]
): string | undefined {
  const children = order.filter(
    (name) => topics.find((t) => t.name === name)?.parent?.name === topic
  );
  return children.length === 1 ? children[0] : undefined;
}

export function openTopicState(
  state: ITopicOpen,
  topic: string,
  topics: ITopic[],
  order: string[],
  defaultMain: string | undefined,
  holdsSets: ReadonlySet<string> = new Set()
): ITopicOpen {
  const main = rootOf(topic, topics);
  const current = state.main === undefined ? defaultMain : state.main;
  const opened = new Set(main === current ? state.opened : []);
  for (const name of topicPath(topic, topics)) opened.add(name);
  let only = holdsSets.has(topic) ? undefined : loneChild(topic, topics, order);
  for (
    ;
    only !== undefined;
    only = holdsSets.has(only) ? undefined : loneChild(only, topics, order)
  ) {
    opened.add(only);
  }
  opened.delete(main);
  return { main, opened };
}

export function openTopicExclusive(
  state: ITopicOpen,
  topic: string,
  topics: ITopic[],
  order: string[],
  defaultMain: string | undefined,
  holdsSets: ReadonlySet<string> = new Set()
): ITopicOpen {
  const next = openTopicState(
    state,
    topic,
    topics,
    order,
    defaultMain,
    holdsSets
  );
  const parent = topics.find((t) => t.name === topic)?.parent?.name;
  const closing = new Set(
    topics
      .filter(
        (t) =>
          t.name !== topic && t.parent?.name === parent && parent !== undefined
      )
      .flatMap((t) =>
        topics
          .map((x) => x.name)
          .filter((name) => topicPath(name, topics).includes(t.name))
      )
  );
  return {
    main: next.main,
    opened: new Set([...next.opened].filter((n) => !closing.has(n))),
  };
}

export function toggleTopicState(
  state: ITopicOpen,
  topic: string,
  expanded: boolean,
  topics: ITopic[],
  order: string[],
  defaultMain: string | undefined,
  holdsSets: ReadonlySet<string> = new Set()
): ITopicOpen {
  if (!expanded) {
    return openTopicState(state, topic, topics, order, defaultMain, holdsSets);
  }
  if (rootOf(topic, topics) === topic) {
    return { main: null, opened: state.opened };
  }
  const below = new Set(
    topics
      .map((t) => t.name)
      .filter((name) => topicPath(name, topics).includes(topic))
  );
  const current = state.main === undefined ? defaultMain : state.main;
  return {
    main: current,
    opened: new Set([...state.opened].filter((name) => !below.has(name))),
  };
}

export function collapseAll(state: ITopicOpen): ITopicOpen {
  return { main: state.main, opened: new Set() };
}

export function expandAll(state: ITopicOpen, topics: ITopic[]): ITopicOpen {
  if (typeof state.main !== "string") return state;
  return {
    main: state.main,
    opened: new Set(
      topics
        .map((t) => t.name)
        .filter(
          (name) => name !== state.main && rootOf(name, topics) === state.main
        )
    ),
  };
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
