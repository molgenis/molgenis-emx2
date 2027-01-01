import { describe, it, expect } from "vitest";
import {
  readDimensionValue,
  classifyPath,
  chooseChart,
  mapGroups,
} from "../../../../app/utils/dashboard/dimension";
import type { IGroupByRow } from "../../../../types/dashboard";
import * as c from "./fixtures";

describe("readDimensionValue", () => {
  const table: [string, IGroupByRow, string[], unknown][] = [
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
    ["a binned number gives value-ordered bars", ["participants"], "valueBars"],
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

describe("mapGroups", () => {
  const table: [string, IGroupByRow[], string[], unknown][] = [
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
      "the null group is labelled <empty> and has id null",
      [{ _count: 5, status: { name: "Active" } }, { _count: 2 }],
      ["status"],
      [
        { key: "Active", label: "Active", id: "Active", count: 5 },
        { key: "<empty>", label: "<empty>", id: null, count: 2 },
      ],
    ],
    [
      "a real term named none is its own group, apart from the null group",
      [{ _count: 5, status: { name: "none" } }, { _count: 2 }],
      ["status"],
      [
        { key: "none", label: "none", id: "none", count: 5 },
        { key: "<empty>", label: "<empty>", id: null, count: 2 },
      ],
    ],
    [
      "a suffix goes only on the group that collides with a name",
      [
        { _count: 5, status: { name: "<empty>" } },
        { _count: 3, status: { name: "Active" } },
        { _count: 2 },
      ],
      ["status"],
      [
        { key: "<empty>", label: "<empty>", id: "<empty>", count: 5 },
        { key: "Active", label: "Active", id: "Active", count: 3 },
        { key: "<empty> (2)", label: "<empty> (2)", id: null, count: 2 },
      ],
    ],
    [
      "a group that is empty at any depth of the path is one <empty> group with the counts summed",
      [
        {
          _count: 40,
          subpopulations: { ageMax: { name: "1,12", label: "x" } },
        },
        { _count: 21, subpopulations: {} },
        { _count: 81 },
      ],
      ["subpopulations", "ageMax"],
      [
        { key: "1 to 12", label: "1 to 12", id: "1,12", count: 40 },
        { key: "<empty>", label: "<empty>", id: null, count: 102 },
      ],
    ],
    [
      "a year shows the label from the server, and its id is the bin name",
      [
        {
          _count: 2,
          collectionStartActual: {
            name: "2001-01-01,2002-01-01",
            label: "2001",
          },
        },
      ],
      ["collectionStartActual"],
      [{ key: "2001", label: "2001", id: "2001-01-01,2002-01-01", count: 2 }],
    ],
    [
      "a number bin reads in words, and its id stays the bin name",
      [
        { _count: 1, participants: { name: ",100", label: "x < 100" } },
        {
          _count: 2,
          participants: { name: "100,1000", label: "100 ≤ x < 1000" },
        },
        { _count: 3, participants: { name: "1000,10000", label: "x" } },
        { _count: 4, participants: { name: "100000,", label: "x ≥ 100000" } },
        { _count: 5 },
      ],
      ["participants"],
      [
        { key: "under 100", label: "under 100", id: ",100", count: 1 },
        {
          key: "100 to 1,000",
          label: "100 to 1,000",
          id: "100,1000",
          count: 2,
        },
        {
          key: "1,000 to 10,000",
          label: "1,000 to 10,000",
          id: "1000,10000",
          count: 3,
        },
        {
          key: "100,000 and over",
          label: "100,000 and over",
          id: "100000,",
          count: 4,
        },
        { key: "<empty>", label: "<empty>", id: null, count: 5 },
      ],
    ],
  ];
  it.each(table)("%s", (_name, rows, path, expected) => {
    expect(mapGroups(rows, path)).toEqual(expected);
  });
});
