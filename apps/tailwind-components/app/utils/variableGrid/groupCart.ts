import type {
  ICartGroup,
  IGridVariable,
  ITopic,
} from "../../../types/variableGrid";
import { cellFromKey } from "./cellKey";

export function groupCart(
  selection: ReadonlySet<string>,
  variables: IGridVariable[],
  topics: ITopic[],
  collectionEvents: string[]
): ICartGroup[] {
  const eventsByVariable = new Map<string, string[]>();
  for (const key of selection) {
    const cell = cellFromKey(key);
    const events = eventsByVariable.get(cell.variable) ?? [];
    events.push(cell.collectionEvent);
    eventsByVariable.set(cell.variable, events);
  }
  const rank = (event: string) => {
    const i = collectionEvents.indexOf(event);
    return i < 0 ? collectionEvents.length : i;
  };
  for (const events of eventsByVariable.values()) {
    events.sort((a, b) => rank(a) - rank(b));
  }

  const known = new Set(topics.map((t) => t.name));
  const groups = new Map<string | undefined, ICartGroup>(
    [...topics.map((t) => t.name), undefined].map((topic) => [
      topic,
      { topic, variables: [] },
    ])
  );
  const listed = new Set<string>();
  for (const variable of variables) {
    const events = eventsByVariable.get(variable.name);
    if (!events) continue;
    listed.add(variable.name);
    const own = (variable.keywords ?? [])
      .map((k) => k.name)
      .filter((name) => known.has(name));
    for (const topic of own.length ? own : [undefined]) {
      groups
        .get(topic)!
        .variables.push({ variable: variable.name, collectionEvents: events });
    }
  }
  for (const [name, events] of eventsByVariable) {
    if (!listed.has(name)) {
      groups
        .get(undefined)!
        .variables.push({ variable: name, collectionEvents: events });
    }
  }
  return [...groups.values()].filter((g) => g.variables.length > 0);
}
