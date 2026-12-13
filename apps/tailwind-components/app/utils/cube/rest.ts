import type { ICubeRow } from "../../../types/cube";
import {
  computeNone,
  computeRest,
  mapGroups,
  type ICubeGroup,
  type PathKind,
} from "./dimension";
import { CUBE_PAGE_SIZE } from "./query";

export const REST_LABEL = "Other groups";

export interface IGroupInput {
  total: number;
  withValue: number;
  pages: ICubeRow[][];
  path: string[];
}

export interface IAssembledGroups {
  groups: ICubeGroup[];
  idByKey: Map<string, string | null>;
  restKey: string | null;
  hasMore: boolean;
  whole: number;
  zoomed: boolean;
}

const countOf = (row: ICubeRow) => row._count ?? 0;
const sumOf = (rows: ICubeRow[]) =>
  rows.reduce((sum, row) => sum + countOf(row), 0);

export function assembleGroups(
  kind: PathKind,
  { total, withValue, pages, path }: IGroupInput
): IAssembledGroups {
  const none = computeNone(total, withValue);
  const noneRows: ICubeRow[] = none > 0 ? [{ _count: none }] : [];
  const last = pages[pages.length - 1] ?? [];
  const full = last.length === CUBE_PAGE_SIZE;

  if (kind === "overlap") {
    const mapped = mapGroups([...pages.flat(), ...noneRows], path);
    return {
      ...mapped,
      restKey: null,
      hasMore: full,
      whole: total,
      zoomed: false,
    };
  }

  const zoomed = pages.length > 1;
  const earlier = pages.slice(0, -1).map((page) => sumOf(page));
  const whole = zoomed ? computeRest(kind, total, earlier, none) ?? 0 : total;
  const rest = computeRest(kind, total, pages.map(sumOf), none) ?? 0;
  const { groups, idByKey } = mapGroups(
    zoomed ? last : [...last, ...noneRows],
    path
  );
  let restKey: string | null = null;
  if (full && rest > 0) {
    restKey = REST_LABEL;
    for (let n = 2; idByKey.has(restKey); n++) restKey = `${REST_LABEL} (${n})`;
    const at = zoomed ? groups.length : groups.length - noneRows.length;
    groups.splice(at, 0, { key: restKey, label: restKey, count: rest });
  }
  return { groups, idByKey, restKey, hasMore: false, whole, zoomed };
}
