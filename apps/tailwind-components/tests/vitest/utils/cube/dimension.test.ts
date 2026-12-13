import { describe, it, expect } from "vitest";
import {
  readDimensionValue,
  classifyPath,
  chooseChart,
  rangeLabel,
  computeRest,
  mapGroups,
  computeNone,
} from "../../../../app/utils/cube/dimension";
import type { ICubeRow } from "../../../../types/cube";
import * as c from "./fixtures";

describe("readDimensionValue", () => {
  const table: [string, ICubeRow, string[], unknown][] = [
    [
      "ontology",
      { _count: 7, status: { name: "Active" } },
      ["status"],
      { name: "Active" },
    ],
    [
      "nested through a list",
      {
        _count: 3,
        subpopulations: { _count: 4, countries: { name: "Netherlands" } },
      },
      ["subpopulations", "countries"],
      { name: "Netherlands" },
    ],
    ["scalar", { _count: 2, multipleEntries: true }, ["multipleEntries"], true],
    [
      "a false scalar stays false",
      { _count: 2, multipleEntries: false },
      ["multipleEntries"],
      false,
    ],
    ["group without the dimension", { _count: 5 }, ["status"], null],
    ["explicit null", { _count: 5, status: null }, ["status"], null],
    [
      "middle node present, leaf missing",
      { _count: 1, subpopulations: { _count: 1 } },
      ["subpopulations", "countries"],
      null,
    ],
    [
      "middle node null",
      { _count: 1, subpopulations: null },
      ["subpopulations", "countries"],
      null,
    ],
  ];
  it.each(table)("%s", (_name, row, path, expected) => {
    expect(readDimensionValue(row, path)).toEqual(expected);
  });
});

describe("classifyPath", () => {
  const table: [string, string[], "split" | "overlap"][] = [
    ["single ontology", ["status"], "split"],
    ["ontology array", ["countries"], "overlap"],
    ["refback then ontology array", ["subpopulations", "countries"], "overlap"],
    ["refback then ontology", ["subpopulations", "status"], "overlap"],
    ["ref_array then ontology", ["dataSources", "status"], "overlap"],
    ["bool", ["multipleEntries"], "split"],
  ];
  it.each(table)("%s", (_name, path, expected) => {
    expect(classifyPath(c.resolve(c.dimension(...path)))).toBe(expected);
  });
});

describe("chooseChart", () => {
  const table: [string, string[], string][] = [
    ["split ontology gives a pie", ["status"], "pie"],
    ["split bool gives a pie", ["multipleEntries"], "pie"],
    ["overlapping ontology array gives bars", ["countries"], "bars"],
    [
      "overlap through a refback gives bars",
      ["subpopulations", "countries"],
      "bars",
    ],
    ["a date gives value-ordered bars", ["collectionStartActual"], "valueBars"],
    [
      "a date below a list is still value-ordered bars",
      ["collectionEvents", "startDate"],
      "valueBars",
    ],
  ];
  it.each(table)("%s", (_name, path, expected) => {
    expect(chooseChart(c.resolve(c.dimension(...path)))).toBe(expected);
  });
});

describe("rangeLabel", () => {
  const table: [string, { from: unknown; to: unknown }, string][] = [
    ["a year", { from: "2001-01-01", to: "2002-01-01" }, "2001"],
    [
      "a datetime year",
      { from: "2001-01-01T00:00:00", to: "2002-01-01T00:00:00" },
      "2001",
    ],
    ["lowest bin", { from: null, to: 18 }, "<18"],
    ["middle bin", { from: 18, to: 65 }, "18–65"],
    ["highest bin", { from: 65, to: null }, "≥65"],
  ];
  it.each(table)("%s", (_name, range, expected) => {
    expect(rangeLabel(range)).toBe(expected);
  });
});

describe("computeRest", () => {
  const table: [string, Parameters<typeof computeRest>, number | null][] = [
    [
      "split: total minus shown minus none",
      ["split", 100, [40, 30, 10], 5],
      15,
    ],
    ["split: nothing left", ["split", 85, [40, 30, 10], 5], 0],
    ["split: no null group", ["split", 80, [40, 30], 0], 10],
    ["split: empty cube", ["split", 0, [], 0], 0],
    ["overlap: has no rest", ["overlap", 100, [90, 80], 0], null],
  ];
  it.each(table)("%s", (_name, args, expected) => {
    expect(computeRest(...args)).toBe(expected);
  });
});

describe("computeNone", () => {
  it("is the total minus the roots with a value", () => {
    expect(computeNone(100, 85)).toBe(15);
  });
});

describe("mapGroups", () => {
  it("labels bool groups Yes and No and keeps true and false as ids", () => {
    const { groups, idByKey } = mapGroups(
      [
        { _count: 4, multipleEntries: true },
        { _count: 1, multipleEntries: false },
      ],
      ["multipleEntries"]
    );
    expect(groups.map((g) => g.label)).toEqual(["Yes", "No"]);
    expect([...idByKey.values()]).toEqual(["true", "false"]);
  });

  it("uses the key when a row has no name", () => {
    const { groups, idByKey } = mapGroups(
      [{ _count: 2, dataSources: { id: "UMCG" } }],
      ["dataSources"]
    );
    expect(groups[0]?.label).toBe("UMCG");
    expect(idByKey.get("UMCG")).toBe("UMCG");
  });

  it("maps rows to keyed groups, with the null group labelled none", () => {
    const { groups, idByKey } = mapGroups(
      [
        { _count: 5, status: { name: "Active" } },
        { _count: 3, status: { name: "Closed" } },
        { _count: 2 },
      ],
      ["status"]
    );
    expect(groups).toEqual([
      { key: "Active", label: "Active", count: 5 },
      { key: "Closed", label: "Closed", count: 3 },
      { key: "none", label: "none", count: 2 },
    ]);
    expect([...idByKey]).toEqual([
      ["Active", "Active"],
      ["Closed", "Closed"],
      ["none", null],
    ]);
  });

  it("adds a suffix only to the group that collides with a name", () => {
    const { groups, idByKey } = mapGroups(
      [
        { _count: 5, status: { name: "none" } },
        { _count: 3, status: { name: "Active" } },
        { _count: 2 },
      ],
      ["status"]
    );
    const keys = groups.map((g) => g.key);
    expect(new Set(keys).size).toBe(3);
    expect(new Set(groups.map((g) => g.label)).size).toBe(3);
    expect(keys.slice(0, 2)).toEqual(["none", "Active"]);
    expect(keys[2]).toMatch(/^none .+/);
    expect(idByKey.get(keys[0] as string)).toBe("none");
    expect(idByKey.get(keys[2] as string)).toBeNull();
  });

  it("reads nested paths and labels years", () => {
    const { groups } = mapGroups(
      [
        {
          _count: 2,
          collectionStartActual: { from: "2001-01-01", to: "2002-01-01" },
        },
        {
          _count: 1,
          collectionStartActual: { from: "2003-01-01", to: "2004-01-01" },
        },
      ],
      ["collectionStartActual"]
    );
    expect(groups.map((g) => g.label)).toEqual(["2001", "2003"]);
  });
});
