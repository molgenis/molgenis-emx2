import { describe, it, expect, vi, beforeEach } from "vitest";
import type {
  IColumn,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import { loadDimensionPaths } from "../../../../app/utils/cube/dimensionNodes";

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

const label = (id: string) => id[0]!.toUpperCase() + id.slice(1);

const column = (
  id: string,
  columnType: IColumn["columnType"],
  extra: Partial<IColumn> = {}
): IColumn => ({ id, label: label(id), columnType, ...extra });

const ref = (
  id: string,
  columnType: IColumn["columnType"],
  refSchemaId: string,
  refTableId: string
): IColumn => column(id, columnType, { refSchemaId, refTableId });

const schemas: Record<string, ITableMetaData[]> = {
  "catalogue-demo": [
    table("catalogue-demo", "Collections", [
      column("name", "STRING"),
      column("status", "ONTOLOGY", {
        description: "Where the collection stands",
      }),
      column("start", "DATE"),
      column("hidden", "ENUM"),
      ref("subpopulations", "REFBACK", "catalogue-demo", "Subpopulations"),
      ref("publisher", "REF", "other-schema", "Organisations"),
      ref("secrets", "REF", "catalogue-demo", "Secrets"),
      column("details", "HEADING"),
    ]),
    table("catalogue-demo", "Subpopulations", [
      column("countries", "ONTOLOGY_ARRAY"),
      column("design", "ONTOLOGY"),
      ref("collections", "REF", "catalogue-demo", "Collections"),
      ref("events", "REF_ARRAY", "catalogue-demo", "Events"),
    ]),
    table("catalogue-demo", "Events", [
      column("kind", "ENUM"),
      ref("visits", "REFBACK", "catalogue-demo", "Visits"),
    ]),
    table("catalogue-demo", "Visits", [
      ref("site", "RADIO", "catalogue-demo", "Sites"),
      ref("lab", "CHECKBOX", "catalogue-demo", "Labs"),
      ref("room", "RADIO", "catalogue-demo", "Rooms"),
      ref("shelf", "RADIO", "catalogue-demo", "Shelves"),
      ref("part", "RADIO", "catalogue-demo", "Parts"),
    ]),
    table("catalogue-demo", "Rooms", [column("id", "INT", { key: 1 })]),
    table("catalogue-demo", "Shelves", [column("code", "STRING", { key: 1 })]),
    table("catalogue-demo", "Parts", [
      column("owner", "REF", { key: 1 }),
      column("name", "STRING", { key: 1 }),
    ]),
    table("catalogue-demo", "Sites", [
      column("code", "STRING", { key: 1 }),
      column("name", "STRING"),
    ]),
    table("catalogue-demo", "Labs", [column("name", "STRING", { key: 1 })]),
    table("catalogue-demo", "Secrets", [column("code", "ONTOLOGY")]),
  ],
  "other-schema": [
    table("other-schema", "Organisations", [column("country", "ONTOLOGY")]),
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
  Subpopulations_cube: {
    _count: "Int",
    countries: "Countries_cube",
    design: "Design_cube",
    collections: "Collections_cube",
    events: "Events_cube",
  },
  Events_cube: { _count: "Int", kind: "String", visits: "Visits_cube" },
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
  otherschema_Organisations_cube: { _count: "Int", country: "Countries_cube" },
};

const introspection = {
  __schema: {
    types: [
      { name: "Int", fields: null },
      ...Object.entries(cubeTypes).map(([name, fields]) => ({
        name,
        fields: Object.entries(fields).map(([field, type]) => ({
          name: field,
          type: { name: type },
        })),
      })),
    ],
  },
};

const requests: { schemaId: string; query: string }[] = [];

beforeEach(() => {
  requests.length = 0;
  vi.stubGlobal(
    "$fetch",
    async (url: string, options: { body: { query: string } }) => {
      const schemaId = url.split("/")[1]!;
      const { query } = options.body;
      requests.push({ schemaId, query });
      if (query.includes("__schema")) {
        if (schemaId !== "catalogue-demo") {
          throw new Error(`cube types asked of ${url}`);
        }
        return { data: introspection };
      }
      return { data: { _schema: { id: schemaId, tables: schemas[schemaId] } } };
    }
  );
});

const load = (rootTableId: string) =>
  loadDimensionPaths("catalogue-demo", rootTableId);

describe("loadDimensionPaths", () => {
  it("lists every path up to three tables deep, as breadcrumbs sorted by label", async () => {
    const paths = await load("Collections");
    expect(paths.map((entry) => entry.label)).toEqual([
      "Publisher › Country",
      "Start",
      "Status",
      "Subpopulations › Countries",
      "Subpopulations › Design",
      "Subpopulations › Events › Kind",
    ]);
    expect(paths.map((entry) => entry.path)).toEqual([
      ["publisher", "country"],
      ["start"],
      ["status"],
      ["subpopulations", "countries"],
      ["subpopulations", "design"],
      ["subpopulations", "events", "kind"],
    ]);
  });

  it("stops at three: nothing sits behind the third table's own refs", async () => {
    const paths = await load("Collections");
    expect(Math.max(...paths.map((entry) => entry.path.length))).toBe(3);
    expect(paths.some((entry) => entry.path.includes("visits"))).toBe(false);
  });

  it("never goes through the same table twice on one path, the root included", async () => {
    const paths = await load("Collections");
    expect(paths.some((entry) => entry.path.includes("collections"))).toBe(
      false
    );
  });

  it("never offers a ref itself, only what lies behind it", async () => {
    const paths = await load("Collections");
    const refs = ["subpopulations", "publisher", "secrets", "events"];
    for (const entry of paths) {
      expect(refs, entry.label).not.toContain(entry.path.at(-1));
    }
  });

  it("hides a field the cube type does not hold", async () => {
    const paths = await load("Collections");
    expect(paths.some((entry) => entry.path.includes("hidden"))).toBe(false);
  });

  it("gives each path its type in plain words and the description of its column", async () => {
    const paths = await load("Collections");
    const byLabel = Object.fromEntries(
      paths.map((entry) => [entry.label, entry])
    );
    expect(byLabel["Status"]).toMatchObject({
      value: "status",
      secondary: "ontology",
      description: "Where the collection stands",
    });
    expect(byLabel["Start"]).toMatchObject({ secondary: "year" });
    expect(byLabel["Start"]).not.toHaveProperty("description");
    expect(byLabel["Subpopulations › Countries"]).toMatchObject({
      value: "subpopulations/countries",
      secondary: "list of terms",
    });
    expect(byLabel["Subpopulations › Events › Kind"]).toMatchObject({
      secondary: "choice",
    });
  });

  it("reads the columns of a ref into another schema from that schema", async () => {
    const paths = await load("Collections");
    const country = paths.find((entry) => entry.value === "publisher/country")!;
    expect(country.columns.map((entry) => entry.id)).toEqual([
      "publisher",
      "country",
    ]);
    expect(country.columns[0]).toMatchObject({
      refSchemaId: "other-schema",
      refTableId: "Organisations",
    });
  });

  it("asks for all the cube types in one introspection request", async () => {
    await load("Collections");
    expect(
      requests.filter(({ query }) => query.includes("__schema"))
    ).toHaveLength(1);
  });

  it("gives a radio or checkbox the whole key of its table, else the name grouping", async () => {
    const paths = await load("Visits");
    const leaves = Object.fromEntries(
      paths.map((entry) => [entry.value, entry.columns.at(-1)!])
    );
    expect(leaves.site).toMatchObject({
      keyIds: ["code"],
      hasName: true,
      refTableId: "Sites",
    });
    for (const id of ["lab", "room", "shelf", "part"]) {
      expect(leaves[id], id).not.toHaveProperty("keyIds");
    }
  });

  it("gives no paths for a table without a cube type", async () => {
    expect(await load("Secrets")).toEqual([]);
  });
});
