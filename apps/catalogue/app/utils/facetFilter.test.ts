import { describe, expect, it, vi } from "vitest";
import type {
  IFilter,
  IOntologyFilter,
  IRefArrayFilter,
} from "../../interfaces/types";
import { matchTerms } from "./buildQueryFilter";
import {
  addTermsWithoutResults,
  buildFacetRequest,
  findMissingNames,
  withDescriptions,
} from "./facetFilter";

const scope = [{ mg_tableclass: { equals: "demo.Collections" } }];
const countedTable = { schemaId: "demo", tableId: "Resources", scope };

function ontologyFilter(
  id: string,
  selected: string[],
  config: Partial<IOntologyFilter["config"]> = {}
): IOntologyFilter {
  return {
    id,
    config: {
      label: id,
      type: "ONTOLOGY",
      ontologyTableId: "Terms",
      ontologySchema: "CatalogueOntologies",
      columnId: id,
      ...config,
    },
    conditions: selected.map((name) => ({ name })),
  };
}

describe("buildFacetRequest", () => {
  const countries = ontologyFilter("countries", ["Finland"]);
  const data = ontologyFilter("dataCategories", ["Survey"], {
    filterTable: "collectionEvents",
  });
  const samples = ontologyFilter("sampleCategories", [], {
    filterTable: "collectionEvents",
  });
  const areas = ontologyFilter("areas", ["Diet"], {
    facetPaths: ["areas", "collectionEvents.areas"],
    buildFilterFunction: (filter: any, conditions: any) => ({
      ...filter,
      _and: [...(filter._and ?? []), { areas: matchTerms(conditions) }],
    }),
  });
  const filters: IFilter[] = [countries, data, samples, areas];
  const finland = {
    countries: { _match_any_including_children: ["Finland"] },
  };
  const survey = {
    collectionEvents: {
      dataCategories: { _match_any_including_children: ["Survey"] },
    },
  };
  const diet = { areas: { _match_any_including_children: ["Diet"] } };

  it("applies the other filters and the page scope, not its own selection", () => {
    expect(buildFacetRequest(filters, countries, countedTable)).toEqual({
      schemaId: "demo",
      tableId: "Resources",
      paths: ["countries"],
      filter: { ...survey, _and: [diet, ...scope] },
    });
  });

  it("keeps conditions on the same sub table at the top level", () => {
    const request = buildFacetRequest(filters, samples, countedTable);

    expect(request.paths).toEqual(["collectionEvents.sampleCategories"]);
    expect(request.filter).toEqual({
      ...finland,
      ...survey,
      _and: [diet, ...scope],
    });
  });

  it("separates the conditions of the other filters from a custom filter", () => {
    const request = buildFacetRequest(filters, areas, countedTable);

    expect(request.paths).toEqual(["areas", "collectionEvents.areas"]);
    expect(request.filter).toEqual({
      _and: [{ ...finland, ...survey }, ...scope],
    });
  });
});

describe("buildFacetRequest for a reference", () => {
  it("applies the facet filter to the row that holds the reference", () => {
    const facetFilter = { mappings: { match: { name: { equals: ["full"] } } } };
    const sources: IRefArrayFilter = {
      id: "sources",
      config: {
        label: "Sources",
        type: "REF_ARRAY",
        facetPaths: ["mappings.source"],
        facetFilter,
        buildFilterFunction: () => ({ mappings: { source: "selected" } }),
      },
      conditions: [{ name: "GenR" }],
    };
    const topics = ontologyFilter("topics", ["Diet"]);

    const request = buildFacetRequest([topics, sources], sources, countedTable);

    expect(request.paths).toEqual(["mappings.source"]);
    expect(request.filter).toEqual({
      ...facetFilter,
      _and: [{ topics: { _match_any_including_children: ["Diet"] } }, ...scope],
    });
  });
});

describe("withDescriptions", () => {
  const request = {
    schemaId: "demo",
    tableId: "Variables",
    paths: [],
    filter: {},
  };
  const genr = { name: "GenR", count: 2 };
  const moba = { name: "MoBa", count: 1 };

  it("loads the description of each option once", async () => {
    const loadFacet = vi
      .fn()
      .mockResolvedValueOnce([genr])
      .mockResolvedValue([genr, moba]);
    const describeOptions = vi.fn(async (names: string[]) =>
      names.map((name) => ({ name, description: `About ${name}` }))
    );
    const load = withDescriptions(loadFacet, describeOptions);

    await load(request);
    expect(await load(request)).toEqual([
      { ...genr, description: "About GenR" },
      { ...moba, description: "About MoBa" },
    ]);
    await load(request);

    expect(describeOptions.mock.calls).toEqual([[["GenR"]], [["MoBa"]]]);
  });

  it("returns the options when the descriptions cannot be loaded", async () => {
    const load = withDescriptions(
      async () => [genr],
      async () => Promise.reject(new Error("down"))
    );

    expect(await load(request)).toMatchObject([genr]);
  });
});

describe("addTermsWithoutResults", () => {
  const options = [
    {
      name: "Europe",
      count: 2,
      children: [{ name: "Finland", count: 2, children: [] }],
    },
  ];
  const spain = { name: "Spain", parent: { name: "Europe" } };
  const kenya = { name: "Kenya", parent: { name: "Africa" } };

  it("finds selected names that are not in the options", () => {
    expect(findMissingNames(options, ["Finland", "Spain"])).toEqual(["Spain"]);
  });

  it("places a term below its parent, or at the top when that is absent", () => {
    const result = addTermsWithoutResults(
      options,
      [spain, kenya],
      ["Spain", "Kenya"]
    );

    expect(result).toMatchObject([
      { name: "Europe", children: [{ name: "Finland" }, { name: "Spain" }] },
      { name: "Kenya", count: 0 },
    ]);
  });

  it("leaves out terms that are not selected, or part of a selected parent", () => {
    expect(addTermsWithoutResults(options, [spain], [])).toBe(options);
    expect(addTermsWithoutResults(options, [spain], ["Europe", "Spain"])).toBe(
      options
    );
  });
});
