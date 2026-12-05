import { describe, expect, it } from "vitest";
import metadataGql from "../../../app/gql/metadata";

describe("shared metadata query", () => {
  it("fetches the display of every column", () => {
    const fields = metadataGql.loc?.source.body.split(/\s+/) ?? [];
    expect(fields).not.toContain("role");
    expect(fields).toContain("display");
  });
});
