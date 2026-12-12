import type {
  Count,
  CountFunction,
  IFacetSelection,
  ICell,
} from "../../../types/variableGrid";
import { variableKey } from "./cellKey";

export interface IFakeParticipant {
  sex: string;
  subpopulation: string;
  ageGroups: Record<string, string>;
  cells: ICell[];
}
export interface IFakeFixture {
  participants: IFakeParticipant[];
  threshold: number;
}

function matches(p: IFakeParticipant, s: IFacetSelection): boolean {
  if (s.sex.length && !s.sex.includes(p.sex)) return false;
  if (s.subpopulations.length && !s.subpopulations.includes(p.subpopulation)) {
    return false;
  }
  if (s.ageGroup?.groups.length) {
    const group = p.ageGroups[s.ageGroup.at];
    if (group === undefined || !s.ageGroup.groups.includes(group)) return false;
  }
  return true;
}

export function fakeCountFunction(fixture: IFakeFixture): CountFunction {
  const toCount = (n: number): Exclude<Count, { kind: "noData" }> =>
    n < fixture.threshold ? { kind: "belowThreshold" } : { kind: "count", n };

  return async (selection) => {
    await new Promise((resolve) => setTimeout(resolve));
    const chosen = fixture.participants.filter((p) => matches(p, selection));
    const perCell = new Map<string, Map<string, number>>();
    const perEvent = new Map<string, number>();
    for (const p of chosen) {
      for (const event of new Set(p.cells.map((c) => c.collectionEvent))) {
        perEvent.set(event, (perEvent.get(event) ?? 0) + 1);
      }
      for (const { variable, collectionEvent } of p.cells) {
        const row =
          perCell.get(variableKey(variable)) ?? new Map<string, number>();
        row.set(collectionEvent, (row.get(collectionEvent) ?? 0) + 1);
        perCell.set(variableKey(variable), row);
      }
    }
    const cells = new Map(
      [...perCell].map(([variable, row]) => [
        variable,
        new Map([...row].map(([event, n]) => [event, toCount(n)])),
      ])
    );
    return {
      total: toCount(chosen.length),
      cells,
      events: new Map([...perEvent].map(([event, n]) => [event, toCount(n)])),
    };
  };
}
