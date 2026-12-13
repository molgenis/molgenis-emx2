import type {
  ICell,
  IGridFilters,
  IGridVariable,
  ITopic,
  IVariableRef,
} from "../../../types/variableGrid";

export function variableKey(variable: IVariableRef): string {
  return JSON.stringify({ table: variable.table, name: variable.name });
}

export function refOf(variable: IGridVariable): IVariableRef {
  return { table: variable.table.name, name: variable.name };
}

export function cellKey(cell: ICell): string {
  return JSON.stringify({
    variable: { table: cell.variable.table, name: cell.variable.name },
    collectionEvent: cell.collectionEvent,
  });
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

export function cellFromKey(key: string): ICell {
  const parsed: unknown = JSON.parse(key);
  if (isRecord(parsed) && isRecord(parsed.variable)) {
    const { table, name } = parsed.variable;
    const { collectionEvent } = parsed;
    if (
      typeof table === "string" &&
      typeof name === "string" &&
      typeof collectionEvent === "string"
    ) {
      return { variable: { table, name }, collectionEvent };
    }
  }
  throw new Error(`Not a cell key: ${key}`);
}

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
    for (const { name } of variable.keywords ?? []) {
      if (!known.has(name)) continue;
      loose.add(name);
      for (const ancestor of topicPath(name, tree)) {
        if (ancestor !== name) subItems.add(ancestor);
      }
    }
  }
  return tree
    .filter((t) => loose.has(t.name) && subItems.has(t.name))
    .map((t) => ({ name: otherGroupName(t.name), parent: { name: t.name } }));
}

export type TableRow =
  | { kind: "topic"; topic: string; depth: number; collapsed: boolean }
  | { kind: "header"; topic: string; depth: number }
  | {
      kind: "parent";
      parent: string;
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

export function parentCollapseKey(topic: string | undefined, parent: string) {
  return JSON.stringify([topic ?? null, parent]);
}

export function tableRows(
  rows: IGridVariable[],
  topics: ITopic[],
  collapsedTopics: ReadonlySet<string>,
  collapsedParents: ReadonlySet<string>,
  topicHeaders = false,
  openParents?: ReadonlySet<string>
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
    byTopic.set(parent, []);
    byTopic.set(t.name, own);
  }
  const inTopic = (topic: string) => byTopic.get(topic) ?? [];

  function variablesOf(
    variables: IGridVariable[],
    topic: string | undefined,
    depth: number
  ): TableRow[] {
    const out: TableRow[] = [];
    const seenParents = new Set<string>();
    const headerBeforeBlock = () => {
      const previous = out.at(-1);
      if (!topicHeaders || topic === undefined) return;
      if (previous?.kind === "variable" || previous?.kind === "parent") return;
      out.push({ kind: "header", topic, depth: depth - 1 });
    };
    for (const variable of variables) {
      const parent = variable.parentVariable?.name;
      if (parent === undefined) {
        headerBeforeBlock();
        out.push({ kind: "variable", variable, topic, depth });
      } else if (!seenParents.has(parent)) {
        seenParents.add(parent);
        const key = parentCollapseKey(topic, parent);
        const collapsed = openParents
          ? !openParents.has(key)
          : collapsedParents.has(key);
        headerBeforeBlock();
        out.push({ kind: "parent", parent, topic, depth, collapsed });
        if (!collapsed) {
          for (const member of variables) {
            if (member.parentVariable?.name === parent) {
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

export function rowsByTopic(
  rows: IGridVariable[],
  topics: ITopic[]
): Map<string, IGridVariable[]> {
  const known = new Set(topics.map((t) => t.name));
  const byTopic = new Map<string, IGridVariable[]>();
  for (const row of rows) {
    const names = new Set<string>();
    for (const { name } of row.keywords ?? []) {
      if (!known.has(name)) continue;
      topicPath(name, topics).forEach((n) => names.add(n));
      const group = otherGroupName(name);
      if (known.has(group)) names.add(group);
    }
    if (names.size === 0 && known.has(OTHER_TOPIC)) names.add(OTHER_TOPIC);
    for (const name of names) {
      const list = byTopic.get(name);
      if (list) list.push(row);
      else byTopic.set(name, [row]);
    }
  }
  return byTopic;
}

const NUMBER = new Intl.NumberFormat("en-US");
const COMPACT = new Intl.NumberFormat("en", {
  notation: "compact",
  maximumFractionDigits: 1,
});
export const exactNumber = (n: number): string => NUMBER.format(n);
export const formatNumber = (n: number): string =>
  n < 1000 ? String(n) : COMPACT.format(n).replace("K", "k");

export function countLabel(count: number, exact = false): string {
  const shown = exact ? exactNumber(count) : formatNumber(count);
  return `${shown} ${count === 1 ? "variable" : "variables"}`;
}

export const MIN_SEARCH_LENGTH = 3;

function searchableText(variable: IGridVariable, exact: boolean): string[] {
  const nameAndLabel = [variable.name, variable.label];
  const rest = [
    variable.description,
    variable.originalLanguageDescription,
    ...(variable.permittedValues ?? []).map((v) => v.label),
  ];
  return [...nameAndLabel, ...(exact ? [] : rest)].filter(
    (t): t is string => !!t
  );
}

export function isSearching(filters: IGridFilters): boolean {
  return filters.search.trim().length >= MIN_SEARCH_LENGTH;
}

function topicsMatching(filters: IGridFilters, term: string): Set<string> {
  const matched = filters.topicTree
    .filter((t) =>
      [t.name, t.label].some((text) => text?.toLowerCase().includes(term))
    )
    .flatMap((t) => [...topicWithDescendants(t.name, filters.topicTree)]);
  return new Set(matched);
}

function selectedVariableKeys(selection: ReadonlySet<string>): Set<string> {
  return new Set(
    [...selection].map((k) => variableKey(cellFromKey(k).variable))
  );
}

export function visibleRows(
  variables: IGridVariable[],
  filters: IGridFilters
): IGridVariable[] {
  const term = filters.search.trim().toLowerCase();
  const searching = isSearching(filters);
  const { counts } = filters;
  const topicHits = searching ? topicsMatching(filters, term) : undefined;
  const selected = filters.selectedOnly
    ? selectedVariableKeys(filters.selectedOnly)
    : undefined;
  return variables.filter((variable) => {
    if (selected && !selected.has(variableKey(refOf(variable)))) return false;
    if (
      searching &&
      !searchableText(variable, filters.exact).some((t) =>
        t.toLowerCase().includes(term)
      ) &&
      !variable.keywords?.some((k) => topicHits?.has(k.name))
    ) {
      return false;
    }
    if (filters.hideWithoutData && counts) {
      const row = counts.cells.get(variableKey(refOf(variable)));
      return filters.collectionEvents.some(
        (e) => (row?.get(e)?.kind ?? "noData") !== "noData"
      );
    }
    return true;
  });
}

export function visibleCollectionEvents(
  rows: IGridVariable[],
  filters: IGridFilters
): string[] {
  const { counts } = filters;
  const selection = filters.selectedOnly;
  if (selection) {
    const inRows = new Set(rows.map((r) => variableKey(refOf(r))));
    const selected = new Set<string>();
    for (const key of selection) {
      const cell = cellFromKey(key);
      if (inRows.has(variableKey(cell.variable)))
        selected.add(cell.collectionEvent);
    }
    return filters.collectionEvents.filter((e) => selected.has(e));
  }
  if (!filters.hideWithoutData || !counts) return filters.collectionEvents;
  return filters.collectionEvents.filter((e) =>
    rows.some(
      (row) =>
        (counts.cells.get(variableKey(refOf(row)))?.get(e)?.kind ??
          "noData") !== "noData"
    )
  );
}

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
  holdsParents: ReadonlySet<string> = new Set()
): ITopicOpen {
  const main = rootOf(topic, topics);
  const current = state.main === undefined ? defaultMain : state.main;
  const opened = new Set(main === current ? state.opened : []);
  for (const name of topicPath(topic, topics)) opened.add(name);
  let only = holdsParents.has(topic)
    ? undefined
    : loneChild(topic, topics, order);
  for (
    ;
    only !== undefined;
    only = holdsParents.has(only) ? undefined : loneChild(only, topics, order)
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
  holdsParents: ReadonlySet<string> = new Set()
): ITopicOpen {
  const next = openTopicState(
    state,
    topic,
    topics,
    order,
    defaultMain,
    holdsParents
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
  holdsParents: ReadonlySet<string> = new Set()
): ITopicOpen {
  if (!expanded) {
    return openTopicState(
      state,
      topic,
      topics,
      order,
      defaultMain,
      holdsParents
    );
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

export function searchExpanded(
  matches: ReadonlySet<string>,
  collapsed: ReadonlySet<string>
): Set<string> {
  return new Set([...matches].filter((name) => !collapsed.has(name)));
}

export const ROW_HEIGHT = 56;
const OVERSCAN = 8;

export function windowOf(scrollTop: number, viewport: number, count: number) {
  return {
    start: Math.max(0, Math.floor(scrollTop / ROW_HEIGHT) - OVERSCAN),
    end: Math.min(
      count,
      Math.ceil((scrollTop + viewport) / ROW_HEIGHT) + OVERSCAN
    ),
  };
}

export function scrollTopFor(
  row: number,
  scrollTop: number,
  viewport: number,
  headerHeight: number
): number {
  const top = row * ROW_HEIGHT;
  if (top < scrollTop) return top;
  const room = viewport - headerHeight;
  if (top + ROW_HEIGHT > scrollTop + room) {
    return Math.max(0, top + ROW_HEIGHT - room);
  }
  return scrollTop;
}

export function enclosingTopics(rows: TableRow[], index: number): string[] {
  const out: string[] = [];
  let depth = Infinity;
  for (let i = Math.min(index, rows.length - 1); i >= 0 && depth > 0; i--) {
    const row = rows[i]!;
    if (row.kind === "topic" && row.depth < depth) {
      out.unshift(row.topic);
      depth = row.depth;
    }
  }
  return out;
}

export function headingStack(rows: TableRow[], scrollTop: number): string[] {
  const top = Math.floor(scrollTop / ROW_HEIGHT);
  const stack: { topic: string; index: number }[] = [];
  for (let depth = 0; ; depth++) {
    let found: { topic: string; index: number } | undefined;
    for (let i = Math.min(top + depth, rows.length - 1); i >= 0; i--) {
      const row = rows[i]!;
      if (row.kind === "topic" && row.depth === depth) {
        found = { topic: row.topic, index: i };
        break;
      }
    }
    if (!found || (stack.length > 0 && found.index < stack.at(-1)!.index))
      break;
    stack.push(found);
  }
  return stack.map((s) => s.topic);
}
