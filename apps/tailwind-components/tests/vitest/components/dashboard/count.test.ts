import { describe, expect, it } from "vitest";
import type { IColumn } from "../../../../../metadata-utils/src/types";
import {
  countTable,
  readCount,
} from "../../../../app/components/dashboard/count";
import {
  toDimensionPath,
  type IDimensionPath,
} from "../../../../app/utils/dimensionNodes";

const ref = (
  id: string,
  refTableId: string,
  columnType: IColumn["columnType"]
): IColumn => ({
  id,
  label: id.toUpperCase(),
  columnType,
  refSchemaId: "demo",
  refTableId,
});
const leaf = (id: string): IColumn => ({
  id,
  label: id,
  columnType: "ONTOLOGY",
});

const subpopulations = ref("subpopulations", "Subpopulations", "REFBACK");
const events = ref("collectionEvents", "CollectionEvents", "REFBACK");
const paths: IDimensionPath[] = [
  toDimensionPath([], leaf("status")),
  toDimensionPath([subpopulations], leaf("countries")),
  toDimensionPath([subpopulations], leaf("status")),
  toDimensionPath([events, subpopulations], leaf("status")),
];

describe("readCount", () => {
  it("reads the count of the root", () => {
    expect(
      readCount({ Collections_groupBy: [{ _count: 102 }] }, "Collections", [])
    ).toBe(102);
  });

  it("follows the path to the count of a reached table", () => {
    const response = {
      Collections_groupBy: [
        { collectionEvents: { subpopulations: { _count: 26 } } },
      ],
    };
    expect(
      readCount(response, "Collections", ["collectionEvents", "subpopulations"])
    ).toBe(26);
  });

  it("is 0 when no row or no node comes back", () => {
    expect(
      readCount({ Collections_groupBy: [] }, "Collections", ["subpopulations"])
    ).toBe(0);
    expect(
      readCount(
        { Collections_groupBy: [{ subpopulations: null }] },
        "Collections",
        ["subpopulations"]
      )
    ).toBe(0);
  });

  it("fails loudly on an answer that holds no groupBy list", () => {
    expect(() => readCount({ errors: [] }, "Collections", [])).toThrow(
      /Collections_groupBy/
    );
  });
});

describe("countTable", () => {
  it("is the root table for an empty path, once the paths are loaded", () => {
    expect(countTable(paths, [], "Collections")).toEqual({
      tableId: "Collections",
    });
    expect(countTable([], [], "Collections")).toEqual({
      tableId: "Collections",
    });
  });

  it("is the target of the last link of a reached table", () => {
    expect(
      countTable(paths, ["collectionEvents", "subpopulations"], "Collections")
    ).toEqual({ tableId: "Subpopulations", schemaId: "demo" });
  });

  it("is null while the paths load, also for the root, so that no tile asks before its cohort filter exists", () => {
    expect(countTable(null, [], "Collections")).toBeNull();
    expect(countTable(null, ["subpopulations"], "Collections")).toBeNull();
  });

  it("is null for a path no dimension path passes through, and for a dimension leaf", () => {
    expect(countTable(paths, ["status"], "Collections")).toBeNull();
    expect(countTable(paths, ["nothing"], "Collections")).toBeNull();
  });

  it("is the target of a table entry itself, as the fields sidebar adds for a table below the loaded depth", () => {
    const deep = ref("visits", "Visits", "REFBACK");
    expect(
      countTable(
        [toDimensionPath([events], deep)],
        ["collectionEvents", "visits"],
        "Collections"
      )
    ).toEqual({ tableId: "Visits", schemaId: "demo" });
  });

  it("is null for a path that ends in an ontology leaf, though the leaf names a table", () => {
    const status: IColumn = {
      ...leaf("status"),
      refSchemaId: "demo",
      refTableId: "Status",
    };
    expect(
      countTable([toDimensionPath([], status)], ["status"], "Collections")
    ).toBeNull();
  });

  it("is null for a link that names no table", () => {
    const loose: IColumn = { id: "x", label: "x", columnType: "REF" };
    expect(
      countTable([toDimensionPath([loose], leaf("a"))], ["x"], "Collections")
    ).toBeNull();
  });
});
