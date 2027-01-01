export interface IDashboardDimension {
  path: string[];
}

export type GroupByValue = string | number | boolean | null | IGroupByRow;

export interface IGroupByRow {
  _count?: number | null;
  _range?: { from: number; to: number };
  _exists?: boolean;
  [field: string]: GroupByValue | undefined;
}

export interface GridSpec {
  columns: number;
  columnWidth: number;
  gap: number;
  rowHeight: number;
}

export interface IDashboardLayout {
  height: 1 | 2 | 3 | 4;
  width: 1 | 2 | 3;
}

export type IDashboardPanel = { id: string; layout: IDashboardLayout } & (
  | {
      kind: "chart";
      dimension: IDashboardDimension;
      view: "chart" | "count";
      hideNone?: boolean;
      selected: (string | null)[];
    }
  | {
      kind: "pivot";
      rows: IDashboardDimension[];
      columns?: IDashboardDimension;
      hideEmpty?: boolean;
      hideSubtotals?: boolean;
      view?: "count";
      hideNone?: boolean;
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
