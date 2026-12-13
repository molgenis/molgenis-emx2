import type { IColumn } from "../../../../../metadata-utils/src/types";
import type { ICubeDimension } from "../../../../types/cube";

const column = (id: string, columnType: IColumn["columnType"]): IColumn => ({
  id,
  label: id,
  columnType,
});

export const columnsOf: Record<string, IColumn> = Object.fromEntries(
  [
    column("status", "ONTOLOGY"),
    column("design", "ONTOLOGY"),
    column("subpopulations", "REFBACK"),
    column("countries", "ONTOLOGY_ARRAY"),
    column("populationAgeGroups", "ONTOLOGY_ARRAY"),
    column("collectionStartActual", "DATE"),
    column("collectionEvents", "REFBACK"),
    column("dataResources", "REF_ARRAY"),
    column("issued", "DATETIME"),
    column("alive", "BOOL"),
  ].map((c) => [c.id, c])
);

export const dimension = (...path: string[]): ICubeDimension => ({
  rootTableId: "Collections",
  path,
});

export const resolve = (d: ICubeDimension): IColumn[] =>
  d.path.map((id) => {
    const found = columnsOf[id];
    if (!found) throw new Error(`fixture has no column ${id}`);
    return found;
  });
