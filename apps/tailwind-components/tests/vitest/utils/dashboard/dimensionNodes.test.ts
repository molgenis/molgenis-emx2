import { describe, it, expect, vi, beforeEach } from "vitest";
import type {
  IColumn,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import {
  loadDimensionPaths,
  loadFields,
  resetGroupByTypes,
} from "../../../../app/utils/dashboard/dimensionNodes";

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

const resourceColumns = (inherited: boolean): IColumn[] =>
  [
    column("name", "STRING"),
    column("design", "ONTOLOGY"),
    {
      ...ref("meetings", "REFBACK", "catalogue-demo", "Meetings"),
      refBackId: "resource",
    },
    ref("funder", "REF", "catalogue-demo", "Funders"),
    ref("sources", "REF_ARRAY", "catalogue-demo", "Resources"),
  ].map((entry) => ({ ...entry, inherited }));

const schemas: Record<string, ITableMetaData[]> = {
  "catalogue-demo": [
    table("catalogue-demo", "Collections", [
      column("name", "STRING"),
      column("status", "ONTOLOGY", {
        description: "Where the collection stands",
        refSchemaId: "catalogue-demo",
        refTableId: "Status",
      }),
      column("start", "DATE"),
      column("people", "NON_NEGATIVE_INT"),
      column("rank", "INT"),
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
    table("catalogue-demo", "Resources", resourceColumns(false)),
    table("catalogue-demo", "Cohorts", [
      ...resourceColumns(true),
      column("status", "ONTOLOGY"),
    ]),
    table("catalogue-demo", "Meetings", [
      column("kind", "ENUM"),
      ref("resource", "REF", "catalogue-demo", "Resources"),
    ]),
    table("catalogue-demo", "Funders", [
      column("country", "ONTOLOGY"),
      {
        ...ref("resources", "REFBACK", "catalogue-demo", "Resources"),
        refBackId: "funder",
      },
    ]),
  ],
  "other-schema": [
    table("other-schema", "Organisations", [column("country", "ONTOLOGY")]),
  ],
};

const groupByTypes: Record<string, Record<string, string>> = {
  Collections_groupBy: {
    _count: "Int",
    name: "String",
    status: "Status_groupBy_linked",
    start: "GroupByDateRange",
    people: "GroupByGroup",
    rank: "Int",
    subpopulations: "Subpopulations_groupBy_linked",
    publisher: "otherschema_Organisations_groupBy_linked",
    secrets: "Secrets_groupBy_linked",
  },
  Subpopulations_groupBy: {
    _count: "Int",
    countries: "Countries_groupBy_linked",
    design: "Design_groupBy_linked",
    collections: "Collections_groupBy_linked",
    events: "Events_groupBy_linked",
  },
  Events_groupBy: {
    _count: "Int",
    kind: "String",
    visits: "Visits_groupBy_linked",
  },
  Visits_groupBy: {
    _count: "Int",
    site: "Sites_groupBy_linked",
    lab: "Labs_groupBy_linked",
    room: "Rooms_groupBy_linked",
    shelf: "Shelves_groupBy_linked",
    part: "Parts_groupBy_linked",
  },
  Sites_groupBy: { _count: "Int", code: "String", name: "String" },
  Rooms_groupBy: { _count: "Int", id: "Int" },
  Shelves_groupBy: { _count: "Int" },
  Parts_groupBy: { _count: "Int", name: "String" },
  otherschema_Organisations_groupBy: {
    _count: "Int",
    country: "Countries_groupBy_linked",
  },
  Cohorts_groupBy: {
    _count: "Int",
    name: "String",
    design: "CatalogueOntologies_CohortDesigns_groupBy_linked",
    status: "CatalogueOntologies_StudyStatus_groupBy_linked",
    meetings: "Meetings_groupBy_linked",
    funder: "Funders_groupBy_linked",
    sources: "Resources_groupBy_linked",
  },
  Resources_groupBy: {
    _count: "Int",
    design: "CatalogueOntologies_CohortDesigns_groupBy_linked",
    meetings: "Meetings_groupBy_linked",
    funder: "Funders_groupBy_linked",
    sources: "Resources_groupBy_linked",
  },
  Meetings_groupBy: {
    _count: "Int",
    kind: "String",
    resource: "Resources_groupBy_linked",
  },
  Funders_groupBy: {
    _count: "Int",
    country: "CatalogueOntologies_Countries_groupBy_linked",
    resources: "Resources_groupBy_linked",
  },
};

groupByTypes.Status_groupBy_linked = {
  _count: "Int",
  name: "String",
  label: "String",
  order: "Int",
};
groupByTypes.Countries_groupBy_linked = {
  _count: "Int",
  name: "String",
  label: "String",
};

const introspection = {
  __schema: {
    types: [
      { name: "Int", fields: null },
      ...Object.entries(groupByTypes).flatMap(([name, fields]) =>
        [name, `${name}_linked`].map((typeName) => ({
          name: typeName,
          fields: Object.entries(fields).map(([field, type]) => ({
            name: field,
            type: { name: type },
          })),
        }))
      ),
    ],
  },
};

let maxOrder: number | null = 1;
const requests: { schemaId: string; query: string }[] = [];

type Answer = (url: string, options: { body: { query: string } }) => unknown;

const answer: Answer = async (url, options) => {
  const schemaId = url.split("/")[1]!;
  const { query } = options.body;
  requests.push({ schemaId, query });
  if (query.includes("__schema")) {
    if (schemaId !== "catalogue-demo") {
      throw new Error(`groupBy types asked of ${url}`);
    }
    return { data: introspection };
  }
  const aggregate = /\{(\w+)_agg\{max\{order\}\}\}/.exec(query);
  if (aggregate) {
    return {
      data: { [`${aggregate[1]}_agg`]: { max: { order: maxOrder } } },
    };
  }
  return { data: { _schema: { id: schemaId, tables: schemas[schemaId] } } };
};

beforeEach(() => {
  requests.length = 0;
  maxOrder = 1;
  resetGroupByTypes();
  vi.stubGlobal("$fetch", answer);
});

const load = (rootTableId: string) =>
  loadDimensionPaths("catalogue-demo", rootTableId);

describe("loadDimensionPaths", () => {
  it("lists every path up to three tables deep, as breadcrumbs: own columns first, then depth two, then three, each sorted by label", async () => {
    const paths = await load("Collections");
    expect(paths.map((entry) => entry.label)).toEqual([
      "People",
      "Start",
      "Status",
      "Publisher › Country",
      "Subpopulations › Countries",
      "Subpopulations › Design",
      "Subpopulations › Events › Kind",
    ]);
    expect(paths.map((entry) => entry.path)).toEqual([
      ["people"],
      ["start"],
      ["status"],
      ["publisher", "country"],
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

  it("lists a number only when its groupBy field is binned", async () => {
    const paths = await load("Collections");
    expect(paths.some((entry) => entry.path.join() === "people")).toBe(true);
    expect(paths.some((entry) => entry.path.join() === "rank")).toBe(false);
  });

  it("hides a field the groupBy type does not hold", async () => {
    const paths = await load("Collections");
    expect(paths.some((entry) => entry.path.includes("hidden"))).toBe(false);
  });

  it("gives each path its MOLGENIS column type and the description of its column", async () => {
    const paths = await load("Collections");
    const byLabel = Object.fromEntries(
      paths.map((entry) => [entry.label, entry])
    );
    expect(byLabel["Status"]).toMatchObject({
      value: "status",
      secondary: "ontology",
      description: "Where the collection stands",
    });
    expect(byLabel["Start"]).toMatchObject({ secondary: "date" });
    expect(byLabel["Start"]).not.toHaveProperty("description");
    expect(byLabel["People"]).toMatchObject({ secondary: "non_negative_int" });
    expect(byLabel["People"]!.columns.at(-1)).toMatchObject({ binned: true });
    expect(byLabel["Subpopulations › Countries"]).toMatchObject({
      value: "subpopulations/countries",
      secondary: "ontology_array",
    });
    expect(byLabel["Subpopulations › Events › Kind"]).toMatchObject({
      secondary: "enum",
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

  it("asks for all the groupBy types in one introspection request", async () => {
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

  it("gives no paths for a table without a groupBy type", async () => {
    expect(await load("Secrets")).toEqual([]);
  });

  it("never steps back over the link it came through, a refback and its ref alike", async () => {
    const paths = await load("Cohorts");
    expect(paths.map((entry) => entry.label)).toEqual([
      "Design",
      "Status",
      "Funder › Country",
      "Meetings › Kind",
      "Sources › Design",
      "Sources › Funder › Country",
      "Sources › Meetings › Kind",
    ]);
  });

  it("asks for the groupBy types once per schema, however many roots it loads", async () => {
    await load("Collections");
    await load("Visits");
    expect(
      requests.filter(({ query }) => query.includes("__schema"))
    ).toHaveLength(1);
  });

  it("asks again after a failed introspection", async () => {
    let calls = 0;
    vi.stubGlobal(
      "$fetch",
      async (url: string, options: Parameters<Answer>[1]) => {
        if (options.body.query.includes("__schema") && ++calls === 1) {
          throw new Error("busy");
        }
        return answer(url, options);
      }
    );
    await expect(load("Collections")).rejects.toThrow();
    expect(await load("Collections")).not.toEqual([]);
  });

  it("marks an ontology leaf whose terms carry an order value, asking the data once", async () => {
    const collections = await load("Collections");
    expect(
      collections.find((entry) => entry.value === "status")!.columns.at(-1)
    ).toMatchObject({ hasOrder: true });
    const asked = requests.filter((entry) => entry.query.includes("_agg"));
    expect(asked).toEqual([
      { schemaId: "catalogue-demo", query: "{Status_agg{max{order}}}" },
    ]);
  });

  it("does not mark an ontology whose type exposes order but whose terms hold none", async () => {
    maxOrder = null;
    const collections = await load("Collections");
    expect(
      collections.find((entry) => entry.value === "status")!.columns.at(-1)
    ).not.toHaveProperty("hasOrder");
  });

  it("marks an ontology leaf whose linked groupBy type exposes order, and no other leaf", async () => {
    const collections = await load("Collections");
    const subpopulations = await load("Subpopulations");
    expect(
      collections.find((entry) => entry.value === "status")!.columns.at(-1)
    ).toMatchObject({ hasOrder: true });
    expect(
      subpopulations
        .find((entry) => entry.value === "countries")!
        .columns.at(-1)
    ).not.toHaveProperty("hasOrder");
    expect(
      collections.find((entry) => entry.value === "start")!.columns.at(-1)
    ).not.toHaveProperty("hasOrder");
  });
});

describe("loadFields", () => {
  const children = async (root: string, ...through: string[]) => {
    let trail: IColumn[] = [];
    for (const id of through) {
      const nodes = await loadFields("catalogue-demo", root, trail);
      const next = nodes.find((node) => node.dimension.path.at(-1) === id);
      if (!next) throw new Error(`No ${id} under ${trail.length} steps`);
      trail = next.dimension.columns;
    }
    return loadFields("catalogue-demo", root, trail);
  };
  const summary = (nodes: Awaited<ReturnType<typeof children>>) =>
    nodes.map((node) => `${node.kind}:${node.dimension.label}`);

  it("lists one level: columns the groupBy type exposes and the refs behind which more lies", async () => {
    expect(summary(await children("Collections"))).toEqual([
      "column:Status",
      "column:Start",
      "column:People",
      "table:Subpopulations",
      "table:Publisher",
    ]);
  });

  it("stops a branch at a table already on its path, the root included", async () => {
    expect(summary(await children("Collections", "subpopulations"))).toEqual([
      "column:Subpopulations › Countries",
      "column:Subpopulations › Design",
      "table:Subpopulations › Events",
    ]);
  });

  it("skips the mirror of the link it came through", async () => {
    expect(summary(await children("Cohorts", "funder"))).toEqual([
      "column:Funder › Country",
    ]);
  });

  it("follows a ref into another schema and reads its columns from there", async () => {
    const [country] = await children("Collections", "publisher");
    expect(country!.dimension.columns[0]).toMatchObject({
      refSchemaId: "other-schema",
    });
    expect(country!.dimension.value).toBe("publisher/country");
  });

  it("has no depth limit, where loadDimensionPaths stops at three tables", async () => {
    const deep = await children(
      "Collections",
      "subpopulations",
      "events",
      "visits"
    );
    expect(deep.map((node) => node.dimension.path.at(-1))).toEqual([
      "site",
      "lab",
      "room",
      "shelf",
      "part",
    ]);
    const paths = await load("Collections");
    expect(paths.some((entry) => entry.path.includes("visits"))).toBe(false);
  });
});
