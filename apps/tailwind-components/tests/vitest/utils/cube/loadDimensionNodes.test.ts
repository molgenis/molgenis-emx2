import { describe, it, expect, vi, beforeEach } from "vitest";
import type {
  IColumn,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import {
  loadChildren,
  loadRootNodes,
  type INavigationNode,
} from "../../../../app/utils/cube/dimensionNodes";

const table = (
  schemaId: string,
  id: string,
  columns: IColumn[]
): ITableMetaData => ({
  id,
  schemaId,
  name: id,
  label: id,
  tableType: "DATA",
  columns,
});

const ref = (
  id: string,
  columnType: IColumn["columnType"],
  refSchemaId: string,
  refTableId: string
): IColumn => ({ id, label: id, columnType, refSchemaId, refTableId });

const schemas: Record<string, ITableMetaData[]> = {
  "catalogue-demo": [
    table("catalogue-demo", "Collections", [
      { id: "name", label: "name", columnType: "STRING" },
      {
        id: "status",
        label: "status",
        columnType: "ONTOLOGY",
        description: "Where the collection stands",
      },
      { id: "start", label: "start", columnType: "DATE" },
      { id: "hidden", label: "hidden", columnType: "ENUM" },
      ref("subpopulations", "REFBACK", "catalogue-demo", "Subpopulations"),
      ref("publisher", "REF", "other-schema", "Organisations"),
      ref("secrets", "REF", "catalogue-demo", "Secrets"),
      { id: "details", label: "details", columnType: "HEADING" },
    ]),
    table("catalogue-demo", "Subpopulations", [
      { id: "countries", label: "countries", columnType: "ONTOLOGY_ARRAY" },
      { id: "design", label: "design", columnType: "ONTOLOGY" },
    ]),
    table("catalogue-demo", "Visits", [
      ref("site", "RADIO", "catalogue-demo", "Sites"),
      ref("lab", "CHECKBOX", "catalogue-demo", "Labs"),
      ref("room", "RADIO", "catalogue-demo", "Rooms"),
      ref("shelf", "RADIO", "catalogue-demo", "Shelves"),
      ref("part", "RADIO", "catalogue-demo", "Parts"),
    ]),
    table("catalogue-demo", "Rooms", [
      { id: "id", label: "id", columnType: "INT", key: 1 },
    ]),
    table("catalogue-demo", "Shelves", [
      { id: "code", label: "code", columnType: "STRING", key: 1 },
    ]),
    table("catalogue-demo", "Parts", [
      { id: "owner", label: "owner", columnType: "REF", key: 1 },
      { id: "name", label: "name", columnType: "STRING", key: 1 },
    ]),
    table("catalogue-demo", "Sites", [
      { id: "code", label: "code", columnType: "STRING", key: 1 },
      { id: "name", label: "name", columnType: "STRING" },
    ]),
    table("catalogue-demo", "Labs", [
      { id: "name", label: "name", columnType: "STRING", key: 1 },
    ]),
    table("catalogue-demo", "Secrets", [
      { id: "code", label: "code", columnType: "ONTOLOGY" },
    ]),
  ],
  "other-schema": [
    table("other-schema", "Organisations", [
      { id: "country", label: "country", columnType: "ONTOLOGY" },
    ]),
  ],
};

const cubeTypes: Record<string, Record<string, string>> = {
  Collections_cube: {
    _count: "Int",
    name: "String",
    status: "Status_cube",
    start: "CubeDateRange",
    subpopulations: "Subpopulations_cube",
    publisher: "otherschema_Organisations_cube",
    secrets: "Secrets_cube",
  },
  Visits_cube: {
    _count: "Int",
    site: "Sites_cube",
    lab: "Labs_cube",
    room: "Rooms_cube",
    shelf: "Shelves_cube",
    part: "Parts_cube",
  },
  Sites_cube: { _count: "Int", code: "String", name: "String" },
  Rooms_cube: { _count: "Int", id: "Int" },
  Shelves_cube: { _count: "Int" },
  Parts_cube: { _count: "Int", name: "String" },
  Subpopulations_cube: { _count: "Int", countries: "Countries_cube" },
  otherschema_Organisations_cube: { _count: "Int", country: "Countries_cube" },
};

beforeEach(() => {
  vi.stubGlobal(
    "$fetch",
    async (url: string, options: { body: { query: string } }) => {
      const typeName = /__type\(name:"([^"]+)"/.exec(options.body.query)?.[1];
      if (!typeName) {
        const schemaId = url.split("/")[1]!;
        return {
          data: { _schema: { id: schemaId, tables: schemas[schemaId] } },
        };
      }
      if (url !== "/catalogue-demo/graphql") {
        throw new Error(`cube type asked of ${url}`);
      }
      const fields = cubeTypes[typeName];
      return {
        data: {
          __type: fields
            ? {
                fields: Object.entries(fields).map(([name, type]) => ({
                  name,
                  type: { name: type },
                })),
              }
            : null,
        },
      };
    }
  );
});

const navigation = (
  nodes: Awaited<ReturnType<typeof loadRootNodes>>,
  id: string
) => nodes.find((node) => node.id === id) as INavigationNode;

describe("loadRootNodes", () => {
  it("gives a radio or checkbox the whole key of its table, else the name grouping", async () => {
    const nodes = await loadRootNodes("catalogue-demo", "Visits");
    const byId = Object.fromEntries(nodes.map((node) => [node.id, node]));
    expect(byId.site).toMatchObject({
      keyIds: ["code"],
      hasName: true,
      refTableId: "Sites",
    });
    for (const id of ["lab", "room", "shelf", "part"]) {
      expect(byId[id], id).not.toHaveProperty("keyIds");
    }
  });

  it("keeps what the cube type holds, as dimensions and lazy navigation, in column order", async () => {
    expect(await loadRootNodes("catalogue-demo", "Collections")).toEqual([
      {
        id: "status",
        label: "status",
        columnType: "ONTOLOGY",
        kind: "dimension",
        description: "Where the collection stands",
      },
      { id: "start", label: "start", columnType: "DATE", kind: "dimension" },
      {
        id: "subpopulations",
        label: "subpopulations",
        columnType: "REFBACK",
        kind: "navigation",
        refSchemaId: "catalogue-demo",
        refTableId: "Subpopulations",
        cubeTypeName: "Subpopulations_cube",
        children: null,
      },
      {
        id: "publisher",
        label: "publisher",
        columnType: "REF",
        kind: "navigation",
        refSchemaId: "other-schema",
        refTableId: "Organisations",
        cubeTypeName: "otherschema_Organisations_cube",
        children: null,
      },
      {
        id: "secrets",
        label: "secrets",
        columnType: "REF",
        kind: "navigation",
        refSchemaId: "catalogue-demo",
        refTableId: "Secrets",
        cubeTypeName: "Secrets_cube",
        children: null,
      },
    ]);
  });

  it("gives no nodes for a table without a cube type", async () => {
    expect(await loadRootNodes("catalogue-demo", "Secrets")).toEqual([]);
  });
});

describe("loadChildren", () => {
  it.each([
    ["subpopulations", ["countries"]],
    ["publisher", ["country"]],
  ])(
    "takes the children of %s from the ref table and the ref's own cube type",
    async (id, expected) => {
      const root = await loadRootNodes("catalogue-demo", "Collections");
      const children = await loadChildren(
        "catalogue-demo",
        navigation(root, id)
      );
      expect(children.map((node) => node.id)).toEqual(expected);
    }
  );

  it("gives no nodes for a ref whose cube type is missing", async () => {
    const root = await loadRootNodes("catalogue-demo", "Collections");
    expect(
      await loadChildren("catalogue-demo", navigation(root, "secrets"))
    ).toEqual([]);
  });
});
