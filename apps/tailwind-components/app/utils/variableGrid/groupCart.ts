import type {
  ICartGroup,
  IGridVariable,
  IVariableRef,
  ITopic,
} from "../../../types/variableGrid";
import { cellFromKey, refOf, variableKey } from "./cellKey";

export function groupCart(
  selection: ReadonlySet<string>,
  variables: IGridVariable[],
  topics: ITopic[],
  collectionEvents: string[]
): ICartGroup[] {
  const selected = new Map<
    string,
    { variable: IVariableRef; events: string[] }
  >();
  for (const key of selection) {
    const cell = cellFromKey(key);
    const id = variableKey(cell.variable);
    const entry = selected.get(id) ?? { variable: cell.variable, events: [] };
    entry.events.push(cell.collectionEvent);
    selected.set(id, entry);
  }
  const rank = (event: string) => {
    const i = collectionEvents.indexOf(event);
    return i < 0 ? collectionEvents.length : i;
  };
  for (const { events } of selected.values()) {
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
    const id = variableKey(refOf(variable));
    const events = selected.get(id)?.events;
    if (!events) continue;
    listed.add(id);
    const own = (variable.keywords ?? [])
      .map((k) => k.name)
      .filter((name) => known.has(name));
    for (const topic of own.length ? own : [undefined]) {
      groups.get(topic)!.variables.push({
        variable: refOf(variable),
        collectionEvents: events,
      });
    }
  }
  for (const [id, { variable, events }] of selected) {
    if (!listed.has(id)) {
      groups
        .get(undefined)!
        .variables.push({ variable, collectionEvents: events });
    }
  }
  return [...groups.values()].filter((g) => g.variables.length > 0);
}
