import type { IFilter } from "../../interfaces/types";

export function collectionsPageFilters(): IFilter[] {
  return [
    {
      id: "type",
      config: {
        label: "Collection type",
        type: "ONTOLOGY",
        ontologyTableId: "ResourceTypes",
        ontologySchema: "CatalogueOntologies",
        // @ts-ignore
        filter: { tags: { equals: "collection" } },
        columnId: "type",
        initialCollapsed: true,
      },
      conditions: [],
    },
    {
      id: "rwdType",
      config: {
        label: "RWD type",
        type: "ONTOLOGY",
        ontologyTableId: "RWDTypes",
        ontologySchema: "CatalogueOntologies",
        columnId: "rwdType",
        initialCollapsed: true,
      },
      conditions: [],
    },
  ];
}
