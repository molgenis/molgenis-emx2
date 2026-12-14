import type { IColumn } from "../../../../metadata-utils/src/types";
import type { CubeOrder, ICubeRow } from "../../../types/cube";
import {
  chooseChart,
  classifyPath,
  mapGroups,
  NONE_LABEL,
  readDimensionValue,
  uniqueKey,
} from "./dimension";
import {
  andFilters,
  hasListNode,
  withValueFilters,
  parentGroupFilters,
  type CubeFilter,
  type ICubeParent,
} from "./filter";
import { buildCubeQuery, buildTotalQuery, CUBE_PAGE_SIZE } from "./query";

export const REST_LABEL = "Other groups";
export const NONE_HINT =
  "Cannot be selected: a filter cannot say that a list holds no value.";

interface IGroupShape {
  key: string;
  label: string;
  count: number;
  hidden: boolean;
}

export type IAxisGroup = IGroupShape &
  (
    | { kind: "group"; id: string }
    | { kind: "none"; id: null; selectable: boolean }
    | { kind: "rest" }
  );
export type IRealGroup = Exclude<IAxisGroup, { kind: "rest" }>;

export interface IAxis {
  groups: IAxisGroup[];
  hasMore: boolean;
  whole: number | null;
}

export interface IAxisSpec {
  root: string;
  columns: IColumn[];
  filter?: CubeFilter;
  order?: CubeOrder;
  parents?: ICubeParent[];
}

export interface IAxisPlan {
  queries: Record<string, string>;
  read: (responses: Record<string, unknown>) => IAxis;
}

interface IPage {
  rows: ICubeRow[];
  more: boolean;
}

export type PageCache = Map<string, IPage>;

export const isReal = (group: IAxisGroup): group is IRealGroup =>
  group.kind !== "rest";

export const canSelect = (group: IAxisGroup): boolean =>
  group.kind === "group" || (group.kind === "none" && group.selectable);

export const isPicked = (group: IAxisGroup, ids: (string | null)[]): boolean =>
  group.kind !== "rest" && ids.includes(group.id);

export const labelsOf = (groups: IAxisGroup[]): Record<string, string> =>
  Object.fromEntries(
    groups.flatMap((group) =>
      group.kind === "group" ? [[group.id, group.label]] : []
    )
  );

export const hintOf = (group: IAxisGroup): string | undefined =>
  group.kind === "none" && !group.selectable ? NONE_HINT : undefined;

export function cubeRows(response: unknown, root: string): ICubeRow[] {
  const rows =
    typeof response === "object" && response !== null
      ? Reflect.get(response, `${root}_cube`)
      : undefined;
  if (!Array.isArray(rows)) {
    throw new Error(
      `The response holds no ${root}_cube list. Open Show query to see it.`
    );
  }
  return rows;
}

export const cubeCount = (response: unknown, root: string): number =>
  cubeRows(response, root)[0]?._count ?? 0;

export const sum = (counts: number[]) => counts.reduce((a, b) => a + b, 0);

export function planAxis(
  spec: IAxisSpec,
  offset: number,
  cache: PageCache
): IAxisPlan {
  const { root, columns, filter } = spec;
  const order = spec.order ?? "count";
  const parents = spec.parents ?? [];
  const path = columns.map((column) => column.id);
  const years = chooseChart(columns, order) === "valueBars";
  const split = order === "count" && classifyPath(columns) === "split";
  const listed = hasListNode(columns);
  const levelFilter = andFilters(filter, ...parentGroupFilters(parents));
  const pageOffsets = years
    ? [0]
    : Array.from(
        { length: Math.floor(offset / CUBE_PAGE_SIZE) + 1 },
        (_, i) => i * CUBE_PAGE_SIZE
      );
  const pages = pageOffsets.map((pageOffset) => ({
    pageOffset,
    name: `page${pageOffset}`,
    text: buildCubeQuery(root, columns, {
      filter,
      order,
      parents,
      offset: pageOffset,
    }),
  }));

  const queries: Record<string, string> = years
    ? {}
    : {
        total: buildTotalQuery(root, levelFilter),
        withValue: buildTotalQuery(
          root,
          andFilters(filter, ...withValueFilters(columns, parents))
        ),
      };
  for (const page of pages) {
    if (!cache.has(page.text)) queries[page.name] = page.text;
  }

  const toPage = (rows: ICubeRow[], pageOffset: number): IPage => {
    if (years) return { rows, more: false };
    const real = listed
      ? rows
          .filter((row) => readDimensionValue(row, path) !== null)
          .slice(pageOffset)
      : rows;
    return {
      rows: real.slice(0, CUBE_PAGE_SIZE),
      more: real.length > CUBE_PAGE_SIZE,
    };
  };

  const read = (responses: Record<string, unknown>): IAxis => {
    const found = pages.map(({ pageOffset, name, text }) => {
      const fetched = responses[name];
      if (fetched !== undefined) {
        cache.set(text, toPage(cubeRows(fetched, root), pageOffset));
      }
      const page = cache.get(text);
      if (!page) throw new Error(`The response for page ${pageOffset} is gone`);
      return page;
    });
    const last = found[found.length - 1] ?? { rows: [], more: false };
    const total = years ? 0 : cubeCount(responses.total, root);
    const none = years ? 0 : total - cubeCount(responses.withValue, root);
    const counts = found.map((page) =>
      sum(page.rows.map((r) => r._count ?? 0))
    );
    const zoomed = split && found.length > 1;
    const rest = split ? total - sum(counts) - none : 0;
    const shown = mapGroups(
      found.flatMap((page) => page.rows),
      path
    );
    const lastStart = shown.length - last.rows.length;
    const taken = new Set(shown.map((group) => group.key));
    const noneGroup = (
      key: string,
      count: number,
      hidden: boolean
    ): IAxisGroup => ({
      key,
      label: key,
      count,
      hidden,
      kind: "none",
      id: null,
      selectable: !listed,
    });
    const groups = shown.map((group, i): IAxisGroup => {
      const hidden = zoomed && i < lastStart;
      return group.id === null
        ? noneGroup(group.key, group.count, hidden)
        : { ...group, hidden, kind: "group", id: group.id };
    });
    if (last.more && rest > 0) {
      const key = uniqueKey(taken, REST_LABEL);
      groups.push({
        key,
        label: key,
        count: rest,
        hidden: false,
        kind: "rest",
      });
    }
    if (none > 0) {
      groups.push(noneGroup(uniqueKey(taken, NONE_LABEL), none, zoomed));
    }
    return {
      groups,
      hasMore: !split && last.more,
      whole: zoomed ? total - sum(counts.slice(0, -1)) - none : null,
    };
  };

  return { queries, read };
}
