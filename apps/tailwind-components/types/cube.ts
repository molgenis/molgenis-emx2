export interface ICubeDimension {
  rootTableId: string;
  path: string[];
}

export type CubeValue =
  | string
  | number
  | boolean
  | null
  | ICubeRow
  | { from: unknown; to: unknown };

export interface ICubeRow {
  _count?: number | null;
  _range?: { from: number; to: number };
  _exists?: boolean;
  [field: string]: CubeValue | undefined;
}

export type ICubePanel =
  | {
      id: string;
      kind: "chart";
      dimension: ICubeDimension;
      view: "chart" | "table";
      drill: string[];
      selected: (string | null)[];
    }
  | {
      id: string;
      kind: "pivot";
      rows: ICubeDimension;
      columns?: ICubeDimension;
      expanded: { at: (string | null)[]; by: ICubeDimension }[];
      selected: { rows: (string | null)[]; columns: (string | null)[] };
    };
