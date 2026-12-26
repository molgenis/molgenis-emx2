export interface IVariableRef {
  table: string;
  name: string;
}
export interface IGridVariable {
  table: { name: string };
  name: string;
  label?: string;
  description?: string;
  originalLanguageDescription?: string;
  keywords?: { name: string }[];
  permittedValues?: { value: string; label: string }[];
  instruments?: { name: string }[];
  parentVariable?: { name: string; label?: string };
}
export interface IGridCollectionEvent {
  name: string;
  description?: string;
}
export interface ITopic {
  name: string;
  label?: string;
  parent?: { name: string };
  definition?: string;
  ontologyTermURI?: string;
}
export interface IFacetOption {
  name: string;
  label?: string;
  ontologyTermURI?: string;
}
export interface IAppliedFilter {
  label: string;
  values: string[];
}
export interface IFacetSelection {
  sex: string[];
  subpopulations: string[];
  ageGroup?: { groups: string[]; at: string };
}
export type Count =
  | { kind: "count"; n: number }
  | { kind: "belowThreshold" }
  | { kind: "noData" };
export interface ICountResult {
  total: Exclude<Count, { kind: "noData" }>;
  cells: ReadonlyMap<string, ReadonlyMap<string, Count>>;
  events?: ReadonlyMap<string, Exclude<Count, { kind: "noData" }>>;
}
export type CountFunction = (
  selection: IFacetSelection
) => Promise<ICountResult>;
export interface ICell {
  variable: IVariableRef;
  collectionEvent: string;
}
export type SelectionScope =
  | { kind: "cell"; cell: ICell }
  | { kind: "row"; variable: IVariableRef }
  | { kind: "column"; collectionEvent: string }
  | { kind: "topic"; topic: string }
  | { kind: "topicEvent"; topic: string; collectionEvent: string }
  | { kind: "parent"; parent: string }
  | {
      kind: "parentEvent";
      topic?: string;
      parent: string;
      collectionEvent: string;
    }
  | { kind: "all" }
  | { kind: "everything" };
export type CheckState = "checked" | "indeterminate" | "unchecked";

export interface IGridFilters {
  search: string;
  exact: boolean;
  topicTree: ITopic[];
  collectionEvents: string[];
  hideWithoutData: boolean;
  counts?: ICountResult;
  selectedOnly?: ReadonlySet<string>;
}
export interface IGridView {
  variables: IGridVariable[];
  topics: ITopic[];
  collectionEvents: string[];
  visibleVariables: ReadonlySet<string>;
  visibleCollectionEvents: ReadonlySet<string>;
  counts: ICountResult;
}
export interface ICartVariable {
  variable: IVariableRef;
  collectionEvents: string[];
}
export interface ICartGroup {
  topic?: string;
  variables: ICartVariable[];
}
