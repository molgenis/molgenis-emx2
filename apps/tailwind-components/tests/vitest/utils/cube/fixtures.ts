import type { IColumn } from "../../../../../metadata-utils/src/types";
import type { ICubeDimension } from "../../../../types/cube";
import type { ICubeColumn } from "../../../../app/utils/cube/leaf";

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
    column("dataSources", "REF_ARRAY"),
    column("startDate", "DATE"),
    column("startDates", "DATE_ARRAY"),
    column("issuedDates", "DATETIME_ARRAY"),
    column("issued", "DATETIME"),
    column("ageGroups", "ONTOLOGY_ARRAY"),
    column("multipleEntries", "BOOL"),
    column("organisation", "REF"),
  ].map((c) => [c.id, c])
);

export const dimension = (...path: string[]): ICubeDimension => ({
  path,
});

export const resolve = (d: ICubeDimension): IColumn[] =>
  d.path.map((id) => {
    const found = columnsOf[id];
    if (!found) throw new Error(`fixture has no column ${id}`);
    return found;
  });

export const withOrder = (column: IColumn): ICubeColumn => ({
  ...column,
  hasOrder: true,
});
