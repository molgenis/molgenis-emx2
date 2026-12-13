import { describe, it, expect } from "vitest";
import type { ITableMetaData } from "../../../../../metadata-utils/src/types";
import {
  parseCubeFields,
  toDimensionNodes,
} from "../../../../app/utils/cube/dimensionNodes";

const collections: ITableMetaData = {
  id: "Collections",
  schemaId: "catalogue-demo",
  name: "Collections",
  label: "Collections",
  tableType: "DATA",
  columns: [
    { id: "name", label: "Name", columnType: "STRING" },
    { id: "status", label: "Status", columnType: "ONTOLOGY" },
    { id: "countries", label: "Countries", columnType: "ONTOLOGY_ARRAY" },
    { id: "collectionStartActual", label: "Start", columnType: "DATE" },
    { id: "hidden", label: "Not in cube", columnType: "ENUM" },
    {
      id: "subpopulations",
      label: "Subpopulations",
      columnType: "REFBACK",
      refSchemaId: "catalogue-demo",
      refTableId: "Subpopulations",
    },
    {
      id: "contact",
      label: "Contact",
      columnType: "SELECT",
      refSchemaId: "catalogue-demo",
      refTableId: "Contacts",
    },
    { id: "details", label: "Details", columnType: "HEADING" },
  ],
};

const introspection = {
  __type: {
    fields: [
      { name: "_count", type: { name: "Int" } },
      { name: "name", type: { name: "String" } },
      { name: "status", type: { name: "Status_cube" } },
      { name: "countries", type: { name: "Countries_cube" } },
      { name: "collectionStartActual", type: { name: "CubeDateRange" } },
      { name: "subpopulations", type: { name: "Subpopulations_cube" } },
      { name: "contact", type: { name: "Contacts_cube" } },
    ],
  },
};

const nodes = toDimensionNodes(collections, parseCubeFields(introspection));
const byId = (id: string) => nodes.find((node) => node.id === id);

describe("parseCubeFields", () => {
  it("maps each field of the cube type to its type name", () => {
    expect(parseCubeFields(introspection)).toEqual({
      _count: "Int",
      name: "String",
      status: "Status_cube",
      countries: "Countries_cube",
      collectionStartActual: "CubeDateRange",
      subpopulations: "Subpopulations_cube",
      contact: "Contacts_cube",
    });
  });
});

describe("toDimensionNodes", () => {
  it("keeps dimensions and navigation columns, in column order", () => {
    expect(nodes.map((node) => [node.id, node.kind])).toEqual([
      ["status", "dimension"],
      ["countries", "dimension"],
      ["collectionStartActual", "dimension"],
      ["subpopulations", "navigation"],
      ["contact", "navigation"],
    ]);
  });

  it("hides a field that is missing from the cube type", () => {
    expect(byId("hidden")).toBeUndefined();
  });

  it("makes a refback and a select navigation, loaded lazily", () => {
    expect(byId("subpopulations")).toEqual({
      id: "subpopulations",
      label: "Subpopulations",
      columnType: "REFBACK",
      kind: "navigation",
      refSchemaId: "catalogue-demo",
      refTableId: "Subpopulations",
      cubeTypeName: "Subpopulations_cube",
      children: null,
    });
    expect(byId("contact")?.kind).toBe("navigation");
  });
});
