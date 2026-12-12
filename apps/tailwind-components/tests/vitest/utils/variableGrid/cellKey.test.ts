import { describe, it, expect } from "vitest";
import {
  cellFromKey,
  cellKey,
  variableKey,
} from "../../../../app/utils/variableGrid/cellKey";

describe("cellKey", () => {
  it("is the JSON of the variable and collection event pair", () => {
    expect(
      cellKey({ variable: { table: "t", name: "a" }, collectionEvent: "b" })
    ).toBe('{"variable":{"table":"t","name":"a"},"collectionEvent":"b"}');
  });

  it("keeps pairs apart when names contain separators", () => {
    expect(
      cellKey({ variable: { table: "t", name: "a|b" }, collectionEvent: "c" })
    ).not.toBe(
      cellKey({ variable: { table: "t", name: "a" }, collectionEvent: "b|c" })
    );
  });
});

describe("variableKey", () => {
  it("keeps same-named variables of different tables apart", () => {
    expect(variableKey({ table: "t1", name: "x" })).not.toBe(
      variableKey({ table: "t2", name: "x" })
    );
  });

  it("keeps a table and name apart when they contain separators", () => {
    expect(variableKey({ table: "a", name: "b|c" })).not.toBe(
      variableKey({ table: "a|b", name: "c" })
    );
  });
});

describe("cellFromKey", () => {
  it("reads back what cellKey wrote", () => {
    const cell = {
      variable: { table: "t", name: "a|b" },
      collectionEvent: '"c"',
    };
    expect(cellFromKey(cellKey(cell))).toEqual(cell);
  });

  it("throws on a key that is not a cell", () => {
    expect(() =>
      cellFromKey('{"variable":"x","collectionEvent":"e"}')
    ).toThrow();
  });
});
