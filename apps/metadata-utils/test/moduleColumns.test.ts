import { describe, expect, it } from "vitest";
import {
  columnsOfSelectedModules,
  selectedModules,
  withModuleColumns,
} from "../src/moduleColumns";
import {
  demoTable,
  inheritanceDemoSchema as schema,
} from "./test-resources/inheritanceDemoSchema";

const columnIds = (columns: { id: string }[]) => columns.map(({ id }) => id);

describe("withModuleColumns", () => {
  it("adds a section per module after the columns of the table, parents first", () => {
    const subject = demoTable("Subject");

    const columns = columnIds(withModuleColumns(subject, schema).columns);

    expect(columns).toEqual([
      ...columnIds(subject.columns),
      "module-CockayneSyndrome",
      "ageOfDiagnosis",
      "weight",
      "module-AdvancedCockayne",
      "neuroDegradationScore",
      "assessmentDate",
      "module-XerodermaPigmentosum",
      "skinSymptoms",
      "skinSeverity",
    ]);
  });

  it("gives a subclass of the root the modules of the root", () => {
    const table = demoTable("ClinicalResearchSubject");

    expect(columnIds(withModuleColumns(table, schema).columns)).toContain(
      "neuroDegradationScore"
    );
  });

  it("offers every module of the root when allowedValues is empty", () => {
    const experiment = withModuleColumns(demoTable("Experiment"), schema);

    const selector = experiment.columns.find(
      (column) => column.id === "experimentType"
    );

    expect(selector?.allowedValues).toEqual(["DNA", "RNA"]);
  });

  it("puts module columns in the module section, not in a section of the root", () => {
    const moduleTable = demoTable("RNA");
    moduleTable.columns.forEach((column) => (column.section = "rootDetails"));
    const changed = {
      ...schema,
      tables: [...schema.tables.filter(({ id }) => id !== "RNA"), moduleTable],
    };

    const readCount = withModuleColumns(
      demoTable("Experiment"),
      changed
    ).columns.find((column) => column.id === "readCount");

    expect(readCount?.section).toEqual("module-RNA");
  });
});

describe("selectedModules", () => {
  const { columns } = demoTable("Subject");

  it.each([
    ["nothing", null, []],
    ["one module", ["XerodermaPigmentosum"], ["XerodermaPigmentosum"]],
    [
      "a module and the module it extends",
      ["AdvancedCockayne"],
      ["AdvancedCockayne", "CockayneSyndrome"],
    ],
  ])("selects %s", (_, diagnoses, expected) => {
    expect([...selectedModules(columns, schema, { diagnoses })]).toEqual(
      expected
    );
  });

  it("reads the single value of a MODULE column", () => {
    const experiment = demoTable("Experiment").columns;

    expect([
      ...selectedModules(experiment, schema, { experimentType: "RNA" }),
    ]).toEqual(["RNA"]);
  });
});

describe("columnsOfSelectedModules", () => {
  it("keeps the columns of the table and of the selected modules only", () => {
    const { columns } = withModuleColumns(demoTable("Experiment"), schema);

    const selected = columnIds(
      columnsOfSelectedModules(columns, schema, { experimentType: "RNA" })
    );

    expect(selected).toContain("runDate");
    expect(selected).toContain("readCount");
    expect(selected).not.toContain("coverage");
    expect(selected).not.toContain("module-DNA");
  });
});
