export interface IGridVariable {
  name: string;
  label?: string;
  description?: string;
  originalLanguageDescription?: string;
  keywords?: { name: string }[];
  permittedValues?: { value: string; label: string }[];
  instruments?: { name: string }[];
  variableSet?: { name: string };
}
export interface IGridCollectionEvent {
  name: string;
  description?: string;
}
export interface ITopic {
  name: string;
  parent?: { name: string };
  definition?: string;
  ontologyTermURI?: string;
}
export interface IFacetOption {
  name: string;
  label?: string;
  ontologyTermURI?: string;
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
}
export type CountFunction = (
  selection: IFacetSelection
) => Promise<ICountResult>;
export interface ICell {
  variable: string;
  collectionEvent: string;
}
export type SelectionScope =
  | { kind: "cell"; cell: ICell }
  | { kind: "row"; variable: string }
  | { kind: "column"; collectionEvent: string }
  | { kind: "topic"; topic: string }
  | { kind: "set"; set: string }
  | { kind: "all" }
  | { kind: "everything" };
export type CheckState = "checked" | "indeterminate" | "unchecked";

export interface IGridFilters {
  search: string;
  exact: boolean;
  topic?: string;
  topics: ITopic[];
  collectionEvents: string[];
  hideWithoutData: boolean;
  counts?: ICountResult;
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
  variable: string;
  collectionEvents: string[];
}
export interface ICartGroup {
  topic?: string;
  variables: ICartVariable[];
}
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
