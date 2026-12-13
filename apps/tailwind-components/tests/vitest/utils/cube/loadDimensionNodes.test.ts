import { describe, it, expect, vi, beforeEach } from "vitest";
import type { ITableMetaData } from "../../../../../metadata-utils/src/types";
import {
  loadChildren,
  loadRootNodes,
  type INavigationNode,
} from "../../../../app/utils/cube/dimensionNodes";

const table = (id: string, columns: ITableMetaData["columns"]) =>
  ({
    id,
    schemaId: "catalogue-demo",
    name: id,
    label: id,
    tableType: "DATA",
    columns,
  } as ITableMetaData);

const tables: Record<string, ITableMetaData> = {
  Collections: table("Collections", [
    {
      id: "subpopulations",
      label: "Subpopulations",
      columnType: "REFBACK",
      refSchemaId: "catalogue-demo",
      refTableId: "Subpopulations",
    },
  ]),
  Subpopulations: table("Subpopulations", [
    { id: "countries", label: "Countries", columnType: "ONTOLOGY_ARRAY" },
    { id: "design", label: "Design", columnType: "ONTOLOGY" },
  ]),
};

const cubeTypes: Record<string, Record<string, string>> = {
  Collections_cube: { _count: "Int", subpopulations: "Subpopulations_cube" },
  Subpopulations_cube: { _count: "Int", countries: "Countries_cube" },
};

beforeEach(() => {
  vi.stubGlobal(
    "$fetch",
    async (_url: string, options: { body: { query: string } }) => {
      const typeName = /__type\(name:"([^"]+)"/.exec(options.body.query)?.[1];
      if (!typeName) {
        return {
          data: {
            _schema: { id: "catalogue-demo", tables: Object.values(tables) },
          },
        };
      }
      return {
        data: {
          __type: {
            fields: Object.entries(cubeTypes[typeName]!).map(
              ([name, type]) => ({ name, type: { name: type } })
            ),
          },
        },
      };
    }
  );
});

describe("loadRootNodes", () => {
  it("reads the root's labels and types from its metadata and its cube type", async () => {
    expect(await loadRootNodes("catalogue-demo", "Collections")).toEqual([
      {
        id: "subpopulations",
        label: "Subpopulations",
        columnType: "REFBACK",
        kind: "navigation",
        refSchemaId: "catalogue-demo",
        refTableId: "Subpopulations",
        cubeTypeName: "Subpopulations_cube",
        children: null,
      },
    ]);
  });
});

describe("loadChildren", () => {
  it("takes the children from the ref table, and hides a field missing from the ref's cube type", async () => {
    const [ref] = await loadRootNodes("catalogue-demo", "Collections");
    const children = await loadChildren(
      "catalogue-demo",
      ref as INavigationNode
    );
    expect(children.map((node) => node.id)).toEqual(["countries"]);
  });
});
