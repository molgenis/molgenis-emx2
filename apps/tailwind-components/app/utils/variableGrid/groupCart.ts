import type {
  ICartGroup,
  IGridVariable,
  ITopic,
} from "../../../types/variableGrid";

export function groupCart(
  selection: ReadonlySet<string>,
  variables: IGridVariable[],
  topics: ITopic[]
): ICartGroup[] {
  const eventsByVariable = new Map<string, string[]>();
  for (const key of selection) {
    const cell = JSON.parse(key) as {
      variable: string;
      collectionEvent: string;
    };
    const events = eventsByVariable.get(cell.variable) ?? [];
    events.push(cell.collectionEvent);
    eventsByVariable.set(cell.variable, events);
  }

  const known = new Set(topics.map((t) => t.name));
  const groups = new Map<string | undefined, ICartGroup>(
    [...topics.map((t) => t.name), undefined].map((topic) => [
      topic,
      { topic, variables: [] },
    ])
  );
  for (const variable of variables) {
    const collectionEvents = eventsByVariable.get(variable.name);
    if (!collectionEvents) continue;
    const own = (variable.keywords ?? [])
      .map((k) => k.name)
      .filter((name) => known.has(name));
    for (const topic of own.length ? own : [undefined]) {
      groups
        .get(topic)!
        .variables.push({ variable: variable.name, collectionEvents });
    }
  }
  return [...groups.values()].filter((g) => g.variables.length > 0);
}
