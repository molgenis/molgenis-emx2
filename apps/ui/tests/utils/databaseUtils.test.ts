import { describe, expect, it } from "vitest";
import { getDatabaseNameError } from "../../app/util/databaseUtils";

describe("getDatabaseNameError", () => {
  it.each([
    "",
    "camelCase",
    "with space",
    "with-dash",
    "with_underscore and spaces",
    "a".repeat(31),
  ])("accepts '%s'", (name) => {
    expect(getDatabaseNameError(name, ["pet store"])).toBe("");
  });

  it.each([
    "1starts with number",
    "underscore_ space",
    "space _underscore",
    "special!",
    "a".repeat(32),
  ])("rejects '%s'", (name) => {
    expect(getDatabaseNameError(name, [])).toContain(
      "Name must start with a letter"
    );
  });

  it("rejects a name that is already in use", () => {
    expect(getDatabaseNameError("pet store", ["pet store"])).toBe(
      "Database 'pet store' already exists"
    );
  });
});
