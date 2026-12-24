import { describe, it, expect } from "vitest";
import {
  readDimensionValue,
  classifyPath,
  chooseChart,
  rangeLabel,
  mapGroups,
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
    ["date array", ["startDates"], "overlap"],
    ["datetime array", ["issuedDates"], "overlap"],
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
    expect(chooseChart(c.resolve(c.dimension(...path)), "count")).toBe(
      expected
    );
  });

  it.each([
    ["status", "bars"],
    ["multipleEntries", "bars"],
    ["countries", "bars"],
    ["collectionStartActual", "valueBars"],
  ])("label order gives horizontal bars for %s", (id, expected) => {
    expect(chooseChart(c.resolve(c.dimension(id)), "label")).toBe(expected);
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

describe("mapGroups", () => {
  const table: [string, ICubeRow[], string[], unknown][] = [
    [
      "bool groups are Yes and No, with true and false as ids",
      [
        { _count: 4, multipleEntries: true },
        { _count: 1, multipleEntries: false },
      ],
      ["multipleEntries"],
      [
        { key: "Yes", label: "Yes", id: "true", count: 4 },
        { key: "No", label: "No", id: "false", count: 1 },
      ],
    ],
    [
      "a term's label shows before its name, and its id stays the name",
      [{ _count: 3, status: { name: "act", label: "Active" } }],
      ["status"],
      [{ key: "Active", label: "Active", id: "act", count: 3 }],
    ],
    [
      "a null label falls back to the name",
      [{ _count: 3, status: { name: "act", label: null } }],
      ["status"],
      [{ key: "act", label: "act", id: "act", count: 3 }],
    ],
    [
      "a row with no name uses its key",
      [{ _count: 2, dataSources: { id: "UMCG" } }],
      ["dataSources"],
      [{ key: "UMCG", label: "UMCG", id: "UMCG", count: 2 }],
    ],
    [
      "the null group is labelled none and has id null",
      [{ _count: 5, status: { name: "Active" } }, { _count: 2 }],
      ["status"],
      [
        { key: "Active", label: "Active", id: "Active", count: 5 },
        { key: "none", label: "none", id: null, count: 2 },
      ],
    ],
    [
      "a suffix goes only on the group that collides with a name",
      [
        { _count: 5, status: { name: "none" } },
        { _count: 3, status: { name: "Active" } },
        { _count: 2 },
      ],
      ["status"],
      [
        { key: "none", label: "none", id: "none", count: 5 },
        { key: "Active", label: "Active", id: "Active", count: 3 },
        { key: "none (2)", label: "none (2)", id: null, count: 2 },
      ],
    ],
    [
      "years are labelled by their start year",
      [
        {
          _count: 2,
          collectionStartActual: { from: "2001-01-01", to: "2002-01-01" },
        },
      ],
      ["collectionStartActual"],
      [{ key: "2001", label: "2001", id: "2001", count: 2 }],
    ],
  ];
  it.each(table)("%s", (_name, rows, path, expected) => {
    expect(mapGroups(rows, path)).toEqual(expected);
  });
});
