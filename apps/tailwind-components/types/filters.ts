import type { Ref, ComputedRef } from "vue";
import type { columnValue, IColumn } from "../../metadata-utils/src/types";
import type { CountedOption } from "../app/utils/fetchCounts";

export interface ActiveFilter {
  columnId: string;
  labelParts: string[];
  displayValue: string;
  values: string[];
}

export type IFilterValue =
  | { operator: "equals" | "notNull" | "isNull"; value: columnValue }
  | { operator: "like" | "in_bin"; value: string[] }
  | { operator: "between"; value: [columnValue, columnValue][] };

export interface IGraphQLFilterEquals {
  equals: unknown;
}

export interface IGraphQLFilterNull {
  is_null?: boolean;
}

export interface IGraphQLFilterMatchAny {
  _match_any: unknown[];
}

export interface IGraphQLFilterMatchAnyIncludingChildren {
  _match_any_including_children: string[];
}

export interface IGraphQLFilterOr {
  _or: Record<string, IGraphQLFilterEquals>[];
}

export type IGraphQLFilterValue =
  | IGraphQLFilterEquals
  | IGraphQLFilterNull
  | IGraphQLFilterMatchAny
  | IGraphQLFilterMatchAnyIncludingChildren
  | IGraphQLFilterOr;

export interface IGraphQLFilter {
  _search?: string;
  _or?: IGraphQLFilter[];
  [columnId: string]:
    | IGraphQLFilterValue
    | IGraphQLFilter[]
    | string
    | undefined;
}

export interface NestedColumnMeta {
  labelParts: string[];
  columnType: string;
  refTableId?: string | null;
  refSchemaId?: string | null;
  refLabel?: string | null;
  allowedValues?: string[];
}

export interface UseFilters {
  filterStates: Ref<Map<string, IFilterValue>>;
  searchValue: Ref<string> | ComputedRef<string>;
  gqlFilter: ComputedRef<IGraphQLFilter>;
  activeFilters: ComputedRef<ActiveFilter[]>;
  setFilter: (columnId: string, value: IFilterValue | null) => void;
  setSearch: (value: string) => void;
  clearFilters: () => void;
  removeFilter: (columnId: string) => void;
  columns: Ref<IColumn[]>;
  visibleFilterIds: Ref<string[]>;
  userHasCustomized: Readonly<Ref<boolean>>;
  visibleColumns: ComputedRef<IColumn[]>;
  toggleFilter: (columnId: string) => void;
  resetFilters: () => void;
  getCountedOptions: (columnId: string) => ComputedRef<CountedOption[]>;
  isCountLoading: (columnId: string) => ComputedRef<boolean>;
  isSaturated: (columnId: string) => ComputedRef<boolean>;
  hasCountError: (columnId: string) => ComputedRef<boolean>;
  nestedColumnMeta: Ref<Map<string, NestedColumnMeta>>;
  registerNestedColumn: (id: string, meta: NestedColumnMeta) => void;
  schemaId: Ref<string> | ComputedRef<string>;
  tableId: Ref<string> | ComputedRef<string>;
  toggleCollapse: (columnId: string) => void;
  isCollapsed: (columnId: string) => boolean;
}

export type FilterBarFilters = Pick<
  UseFilters,
  | "visibleColumns"
  | "filterStates"
  | "isCollapsed"
  | "toggleCollapse"
  | "removeFilter"
  | "setFilter"
  | "getCountedOptions"
  | "isCountLoading"
  | "isSaturated"
  | "hasCountError"
  | "nestedColumnMeta"
> &
  Partial<
    Pick<
      UseFilters,
      | "registerNestedColumn"
      | "visibleFilterIds"
      | "toggleFilter"
      | "resetFilters"
    >
  >;
