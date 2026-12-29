export interface ICubeDimension {
  path: string[];
}

export type CubeValue = string | number | boolean | null | ICubeRow;

export interface ICubeRow {
  _count?: number | null;
  _range?: { from: number; to: number };
  _exists?: boolean;
  [field: string]: CubeValue | undefined;
}

export interface GridSpec {
  columns: number;
  columnWidth: number;
  gap: number;
  rowHeight: number;
}

export type CubeOrder = "count" | "ontology" | "label";

export interface ICubeLayout {
  height: 1 | 2 | 3 | 4;
  width: 1 | 2 | 3;
}

export type ICubePanel = { id: string; layout: ICubeLayout } & (
  | {
      kind: "chart";
      dimension: ICubeDimension;
      view: "chart" | "table";
      order: CubeOrder;
      drill: string[];
      selected: (string | null)[];
    }
  | {
      kind: "pivot";
      rows: [ICubeDimension, ...ICubeDimension[]];
      columns?: ICubeDimension;
      hideEmpty?: boolean;
      order: CubeOrder;
      selected: { rows: (string | null)[]; columns: (string | null)[] };
    }
  | { kind: "count"; path: string[] }
);

export interface CubePageState {
  root: string | null;
  panels: ICubePanel[];
  dashboard: string | null;
}

export type CubeSavedState = Pick<CubePageState, "root" | "panels">;

export interface ISavedDashboard {
  name: string;
  role: string | null;
  state: CubeSavedState;
}

export interface IDashboardDraft {
  name: string;
  role: string | null;
}
