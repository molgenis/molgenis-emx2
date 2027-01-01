import type { IColumn } from "../../../../metadata-utils/src/types";
import type { DashboardOrder, IGroupByRow } from "../../../types/dashboard";
import {
  chooseChart,
  classifyPath,
  groupId,
  mapGroups,
  NONE_LABEL,
  readDimensionValue,
  uniqueKey,
  type IGroupByGroup,
} from "./dimension";
import {
  andFilters,
  hasListNode,
  hasValueFilter,
  type GroupByFilter,
} from "./filter";
import {
  buildGroupByQuery,
  buildTotalQuery,
  GROUP_BY_PAGE_SIZE,
} from "./query";

export const REST_LABEL = "Other groups";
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
  filter?: GroupByFilter;
  order?: DashboardOrder;
  dropNone?: boolean;
}

export interface IAxisPlan {
  queries: Record<string, string>;
  read: (responses: Record<string, unknown>) => IAxis;
}

interface IPage {
  rows: IGroupByRow[];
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

export function groupByRows(response: unknown, root: string): IGroupByRow[] {
  const rows =
    typeof response === "object" && response !== null
      ? Reflect.get(response, `${root}_groupBy`)
      : undefined;
  if (!Array.isArray(rows)) {
    throw new Error(
      `The response holds no ${root}_groupBy list. Open the panel settings and Show query to see it.`
    );
  }
  return rows;
}

export const groupByCount = (response: unknown, root: string): number =>
  groupByRows(response, root)[0]?._count ?? 0;

export const sum = (counts: number[]) => counts.reduce((a, b) => a + b, 0);

export function planAxis(
  spec: IAxisSpec,
  offset: number,
  cache: PageCache
): IAxisPlan {
  const { root, columns, filter } = spec;
  const order = spec.order ?? "count";
  const path = columns.map((column) => column.id);
  const years = chooseChart(columns, order) === "valueBars";
  const split = chooseChart(columns, order) === "pie";
  const listed = hasListNode(columns);
  const pageOffsets = years
    ? [0]
    : Array.from(
        { length: Math.floor(offset / GROUP_BY_PAGE_SIZE) + 1 },
        (_, i) => i * GROUP_BY_PAGE_SIZE
      );
  const pages = pageOffsets.map((pageOffset) => ({
    pageOffset,
    name: `page${pageOffset}`,
    text: buildGroupByQuery(root, columns, {
      filter,
      order,
      offset: pageOffset,
    }),
  }));

  const queries: Record<string, string> = years
    ? {}
    : {
        total: buildTotalQuery(root, filter),
        withValue: buildTotalQuery(
          root,
          andFilters(filter, hasValueFilter(columns))
        ),
      };
  for (const page of pages) {
    if (!cache.has(page.text)) queries[page.name] = page.text;
  }

  const toPage = (rows: IGroupByRow[], pageOffset: number): IPage => {
    if (years) {
      return {
        rows: spec.dropNone
          ? rows.filter((row) => readDimensionValue(row, path) !== null)
          : rows,
        more: false,
      };
    }
    const real = listed
      ? rows
          .filter((row) => readDimensionValue(row, path) !== null)
          .slice(pageOffset)
      : rows;
    return {
      rows: real.slice(0, GROUP_BY_PAGE_SIZE),
      more: real.length > GROUP_BY_PAGE_SIZE,
    };
  };

  const read = (responses: Record<string, unknown>): IAxis => {
    const found = pages.map(({ pageOffset, name, text }) => {
      const fetched = responses[name];
      if (fetched !== undefined) {
        cache.set(text, toPage(groupByRows(fetched, root), pageOffset));
      }
      const page = cache.get(text);
      if (!page) throw new Error(`The response for page ${pageOffset} is gone`);
      return page;
    });
    const last = found[found.length - 1] ?? { rows: [], more: false };
    const total = years ? 0 : groupByCount(responses.total, root);
    const none = years ? 0 : total - groupByCount(responses.withValue, root);
    const counts = found.map((page) =>
      sum(page.rows.map((r) => r._count ?? 0))
    );
    const zoomed = split && found.length > 1;
    const rest = split ? total - sum(counts) - none : 0;
    const shown = mapGroups(
      found.flatMap((page) => page.rows),
      path
    );
    const groups = assemble(shown, {
      listed,
      zoomed,
      lastStart: shown.length - last.rows.length,
      rest: last.more ? rest : 0,
      none,
    });
    return {
      groups,
      hasMore: !split && last.more,
      whole: zoomed ? total - sum(counts.slice(0, -1)) - none : null,
    };
  };

  return { queries, read };
}

interface IAssembly {
  listed: boolean;
  zoomed: boolean;
  lastStart: number;
  rest: number;
  none: number;
}

function assemble(shown: IGroupByGroup[], o: IAssembly): IAxisGroup[] {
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
    selectable: !o.listed,
  });
  const groups = shown.map((group, i): IAxisGroup => {
    const hidden = o.zoomed && i < o.lastStart;
    return group.id === null
      ? noneGroup(group.key, group.count, hidden)
      : { ...group, hidden, kind: "group", id: group.id };
  });
  if (o.rest > 0) {
    const key = uniqueKey(taken, REST_LABEL);
    groups.push({
      key,
      label: key,
      count: o.rest,
      hidden: false,
      kind: "rest",
    });
  }
  if (o.none > 0) {
    groups.push(noneGroup(uniqueKey(taken, NONE_LABEL), o.none, o.zoomed));
  }
  return groups;
}

export interface ILevelSpec {
  columns: IColumn[];
  above: IColumn[][];
  order: DashboardOrder;
  offsets: Record<string, number>;
  dropNone?: boolean;
}

export interface ILevelParent {
  at: (string | null)[];
  count: number;
}

export function readLevel(
  spec: ILevelSpec,
  parents: ILevelParent[],
  pairs: IGroupByRow[],
  valued: IGroupByRow[]
): Map<string, IAxis> {
  const { columns, order } = spec;
  const path = columns.map((column) => column.id);
  const abovePaths = spec.above.map((level) => level.map((c) => c.id));
  const parentOf = (row: IGroupByRow) =>
    JSON.stringify(abovePaths.map((above) => groupId(row, above)));
  const years = chooseChart(columns, order) === "valueBars";
  const split = chooseChart(columns, order) === "pie";
  const listed = hasListNode(columns);
  const byParent = new Map<string, IGroupByRow[]>();
  for (const row of pairs) {
    byParent.set(parentOf(row), [...(byParent.get(parentOf(row)) ?? []), row]);
  }
  const withValue = new Map(
    valued.map((row) => [parentOf(row), row._count ?? 0])
  );
  return new Map(
    parents.map(({ at, count }) => {
      const key = JSON.stringify(at);
      const rows = (byParent.get(key) ?? []).filter(
        (row) =>
          (years && !spec.dropNone) || readDimensionValue(row, path) !== null
      );
      const counts = sum(rows.map((row) => row._count ?? 0));
      const known =
        classifyPath(columns) === "split" ? counts : withValue.get(key) ?? 0;
      const offset = spec.offsets[key] ?? 0;
      const end = offset + GROUP_BY_PAGE_SIZE;
      const more = !years && rows.length > end;
      const shown = mapGroups(years ? rows : rows.slice(0, end), path);
      const zoomed = split && offset > 0;
      const none = years ? 0 : count - known;
      const rest = split && more ? known - sum(shown.map((g) => g.count)) : 0;
      const groups = assemble(shown, {
        listed,
        zoomed,
        lastStart: offset,
        rest,
        none,
      });
      const whole = zoomed
        ? known - sum(shown.slice(0, offset).map((g) => g.count))
        : null;
      return [key, { groups, hasMore: !split && more, whole }];
    })
  );
}
