export interface IDashboardDimension {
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

export type DashboardOrder = "count" | "ontology" | "label";

export interface IDashboardLayout {
  height: 1 | 2 | 3 | 4;
  width: 1 | 2 | 3;
}

export type IDashboardPanel = { id: string; layout: IDashboardLayout } & (
  | {
      kind: "chart";
      dimension: IDashboardDimension;
      view: "chart" | "table";
      order: DashboardOrder;
      drill: string[];
      selected: (string | null)[];
    }
  | {
      kind: "pivot";
      rows: [IDashboardDimension, ...IDashboardDimension[]];
      columns?: IDashboardDimension;
      hideEmpty?: boolean;
      order: DashboardOrder;
      selected: { rows: (string | null)[]; columns: (string | null)[] };
    }
  | { kind: "count"; path: string[] }
);

export interface DashboardState {
  root: string | null;
  panels: IDashboardPanel[];
  dashboard: string | null;
}

export type DashboardSavedState = Pick<DashboardState, "root" | "panels">;

export interface ISavedDashboard {
  name: string;
  role: string | null;
  state: DashboardSavedState;
}

export interface IDashboardDraft {
  name: string;
  role: string | null;
}
