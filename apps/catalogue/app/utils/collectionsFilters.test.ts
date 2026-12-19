import { describe, expect, it } from "vitest";
import { collectionsPageFilters } from "./collectionsFilters";

describe("collectionsPageFilters", () => {
  it("puts the RWD type filter right after the collection type filter", () => {
    const ids = collectionsPageFilters().map((f) => f.id);
    expect(ids.indexOf("rwdType")).toBe(ids.indexOf("type") + 1);
    expect(ids.indexOf("type")).toBeGreaterThanOrEqual(0);
  });

  it("filters the RWD type column on the RWD types ontology", () => {
    expect(
      collectionsPageFilters().find((f) => f.id === "rwdType")?.config
    ).toMatchObject({
      label: "RWD type",
      type: "ONTOLOGY",
      ontologyTableId: "RWDTypes",
      ontologySchema: "CatalogueOntologies",
      columnId: "rwdType",
      initialCollapsed: true,
    });
  });
});
