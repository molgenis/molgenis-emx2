import { describe, expect, it } from "vitest";
import metadataGql from "../../../app/gql/metadata";

describe("shared metadata query", () => {
  it("fetches the display of every column", () => {
    const fields = metadataGql.loc?.source.body.split(/\s+/) ?? [];
    expect(fields).toContain("display");
  });

  it("fetches what says which columns belong to a module", () => {
    const fields = metadataGql.loc?.source.body.split(/\s+/) ?? [];
    expect(fields).toEqual(
      expect.arrayContaining(["inheritNames", "inherited", "table"])
    );
  });
});
