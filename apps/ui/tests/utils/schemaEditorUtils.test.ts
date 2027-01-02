import { describe, expect, it } from "vitest";
import {
  addTable,
  applyTableRename,
  columnBadges,
  columnNameError,
  extendableTableNames,
  findLocalRootTable,
  insertColumn,
  isColumnOwnerDropped,
  isCrossSchemaSubclass,
  isRootTable,
  moveColumn,
  otherSchemaNames,
  parentTableOptions,
  parseLocales,
  refBackCandidates,
  resolveInheritName,
  tableNameError,
  toEditorSchema,
  toFormMetadata,
  toggleDropColumn,
  toggleDropTable,
  toInheritSchemaName,
  toSaveTables,
  updateTable,
  type IEditorColumn,
  type IEditorSchema,
  type IEditorTable,
} from "../../app/util/schemaEditorUtils";

const SCHEMA_NAME = "hospitalSchema";

function column(
  name: string,
  table: string,
  extra: Partial<IEditorColumn> = {}
): IEditorColumn {
  return { name, table, columnType: "STRING", oldName: name, ...extra };
}

function hospitalSchema(): IEditorSchema {
  return toEditorSchema({
    name: SCHEMA_NAME,
    tables: [
      {
        name: "Hospital",
        tableType: "DATA",
        columns: [
          column("name", "Hospital", { key: 1, position: 1 }),
          column("city", "Hospital", { position: 2 }),
          column("mg_draft", "Hospital", { position: 3 }),
        ],
      },
      {
        name: "Patient",
        tableType: "DATA",
        columns: [
          column("id", "Patient", { key: 1, position: 1 }),
          column("hospital", "Patient", {
            columnType: "REF",
            refTableName: "Hospital",
            position: 3,
          }),
          column("name", "Patient", { position: 2 }),
        ],
      },
      {
        name: "Inpatient",
        tableType: "DATA",
        inheritName: "Patient",
        columns: [
          column("id", "Patient", { inherited: true, position: 1 }),
          column("ward", "Inpatient", { position: 4 }),
        ],
      },
      {
        name: "Diagnoses",
        tableType: "ONTOLOGIES",
        columns: [column("name", "Diagnoses")],
      },
    ],
  });
}

function patientTable(schema: IEditorSchema): IEditorTable {
  return schema.tables.find((table) => table.name === "Patient")!;
}

describe("loading a schema into the editor", () => {
  it("lists only root tables, with their subclasses nested", () => {
    const schema = hospitalSchema();
    expect(schema.tables.map((table) => table.name)).toEqual([
      "Hospital",
      "Patient",
    ]);
    expect(patientTable(schema).subclasses?.map((sub) => sub.name)).toEqual([
      "Inpatient",
    ]);
  });

  it("moves subclass columns into the root table, sorted by position", () => {
    const schema = hospitalSchema();
    expect(patientTable(schema).columns.map((col) => col.name)).toEqual([
      "id",
      "name",
      "hospital",
      "ward",
    ]);
  });

  it("drops system and inherited columns", () => {
    const schema = hospitalSchema();
    expect(schema.tables[0]!.columns.map((col) => col.name)).toEqual([
      "name",
      "city",
    ]);
  });

  it("separates ontologies from data tables", () => {
    expect(hospitalSchema().ontologies.map((table) => table.name)).toEqual([
      "Diagnoses",
    ]);
  });

  it("keeps a cross schema subclass as a root table", () => {
    const schema = toEditorSchema({
      name: SCHEMA_NAME,
      tables: [
        {
          name: "Doctor",
          inheritName: "Person",
          inheritSchemaName: "otherSchema",
          columns: [],
        },
      ],
    });
    expect(schema.tables.map((table) => table.name)).toEqual(["Doctor"]);
  });
});

describe("saving the editor schema", () => {
  it("sends subclasses as tables of their own with their own columns", () => {
    const payload = toSaveTables(hospitalSchema());
    expect(payload.map((table) => table.name)).toEqual([
      "Hospital",
      "Patient",
      "Inpatient",
      "Diagnoses",
    ]);
    expect(payload[2]!.columns.map((col) => col.name)).toEqual(["ward"]);
    expect(payload[1]!.subclasses).toBeUndefined();
  });

  it("does not change the schema being edited", () => {
    const schema = hospitalSchema();
    toSaveTables(schema);
    expect(patientTable(schema).columns).toHaveLength(4);
    expect(patientTable(schema).subclasses).toHaveLength(1);
  });

  it("trims allowed values of enum columns and drops blanks", () => {
    const schema = hospitalSchema();
    schema.tables[0]!.columns.push(
      column("level", "Hospital", {
        columnType: "ENUM",
        allowedValues: [" low ", "", "  ", "high"],
      }),
      column("beds", "Hospital", { columnType: "INT", allowedValues: ["x"] })
    );
    const [hospital] = toSaveTables(schema);
    expect(hospital!.columns[2]!.allowedValues).toEqual(["low", "high"]);
    expect("allowedValues" in hospital!.columns[3]!).toBe(false);
  });

  it("sends emptied semantics as an empty list", () => {
    const schema = hospitalSchema();
    schema.tables[0]!.semantics = [""];
    schema.tables[0]!.columns[0]!.semantics = [" ", " schema:name "];
    const [hospital] = toSaveTables(schema);
    expect(hospital!.semantics).toEqual([]);
    expect(hospital!.columns[0]!.semantics).toEqual(["schema:name"]);
  });

  it("does not send computed fields", () => {
    const schema = hospitalSchema();
    schema.tables[0]!.columns[0]!.inherited = false;
    const [hospital] = toSaveTables(schema);
    expect("inherited" in hospital!.columns[0]!).toBe(false);
  });
});

describe("renaming tables", () => {
  it("retags the columns and subclasses of a renamed root table", () => {
    const schema = hospitalSchema();
    const patient = patientTable(schema);
    updateTable(schema, patient, { ...patient, name: "Person" });
    expect(patient.columns.map((col) => col.table)).toEqual([
      "Person",
      "Person",
      "Person",
      "Inpatient",
    ]);
    expect(patient.subclasses![0]!.inheritName).toBe("Person");
    expect(patient.oldName).toBe("Patient");
  });

  it("retags only the columns of a renamed subclass", () => {
    const schema = hospitalSchema();
    const inpatient = patientTable(schema).subclasses![0]!;
    updateTable(schema, inpatient, { ...inpatient, name: "Admitted" });
    expect(patientTable(schema).columns.map((col) => col.table)).toEqual([
      "Patient",
      "Patient",
      "Patient",
      "Admitted",
    ]);
    expect(toSaveTables(schema)[2]!.columns.map((col) => col.name)).toEqual([
      "ward",
    ]);
  });

  it("leaves columns alone when the name is kept", () => {
    const table: IEditorTable = {
      name: "Patient",
      columns: [column("id", "Patient")],
    };
    applyTableRename(table, "Patient", "Patient");
    expect(table.columns[0]!.table).toBe("Patient");
  });
});

describe("adding and deleting tables", () => {
  it("adds a table that extends a local table to that root table", () => {
    const schema = hospitalSchema();
    addTable(schema, {
      name: "Outpatient",
      inheritName: "Inpatient",
      columns: [],
    });
    expect(
      patientTable(schema).subclasses!.map((subclass) => subclass.name)
    ).toEqual(["Outpatient", "Inpatient"]);
  });

  it("adds a table without a local parent as a root table", () => {
    const schema = hospitalSchema();
    addTable(schema, { name: "Doctor", columns: [] });
    expect(schema.tables.map((table) => table.name)).toContain("Doctor");
  });

  it("marks a saved table for deletion and can undo that", () => {
    const schema = hospitalSchema();
    const hospital = schema.tables[0]!;
    toggleDropTable(schema, hospital);
    expect(hospital.drop).toBe(true);
    toggleDropTable(schema, hospital);
    expect("drop" in hospital).toBe(false);
  });

  it("removes a new subclass together with its columns", () => {
    const schema = hospitalSchema();
    const patient = patientTable(schema);
    addTable(schema, {
      name: "Outpatient",
      inheritName: "Patient",
      columns: [],
    });
    insertColumn(
      patient,
      4,
      column("clinic", "Outpatient", { oldName: undefined })
    );
    toggleDropTable(schema, patient.subclasses![0]!);
    expect(patient.subclasses!.map((subclass) => subclass.name)).toEqual([
      "Inpatient",
    ]);
    expect(patient.columns.map((col) => col.name)).not.toContain("clinic");
  });

  it("drops the columns of a subclass marked for deletion", () => {
    const schema = hospitalSchema();
    const patient = patientTable(schema);
    toggleDropTable(schema, patient.subclasses![0]!);
    expect(isColumnOwnerDropped(patient, patient.columns[3]!)).toBe(true);
    expect(isColumnOwnerDropped(patient, patient.columns[0]!)).toBe(false);
  });

  it("marks a saved ontology for deletion", () => {
    const schema = hospitalSchema();
    toggleDropTable(schema, schema.ontologies[0]!);
    expect(schema.ontologies[0]!.drop).toBe(true);
  });
});

describe("editing columns", () => {
  it("inserts a column and renumbers the positions", () => {
    const schema = hospitalSchema();
    const hospital = schema.tables[0]!;
    insertColumn(hospital, 1, column("country", "Hospital"));
    expect(hospital.columns.map((col) => [col.name, col.position])).toEqual([
      ["name", 1],
      ["country", 2],
      ["city", 3],
    ]);
  });

  it("moves a column and ignores moves past the ends", () => {
    const schema = hospitalSchema();
    const hospital = schema.tables[0]!;
    moveColumn(hospital, 1, 0);
    expect(hospital.columns.map((col) => col.name)).toEqual(["city", "name"]);
    moveColumn(hospital, 0, -1);
    expect(hospital.columns.map((col) => col.name)).toEqual(["city", "name"]);
  });

  it("removes a new column but marks a saved column for deletion", () => {
    const schema = hospitalSchema();
    const hospital = schema.tables[0]!;
    const newColumn = column("country", "Hospital", { oldName: undefined });
    insertColumn(hospital, 2, newColumn);
    toggleDropColumn(hospital, newColumn);
    expect(hospital.columns.map((col) => col.name)).toEqual(["name", "city"]);
    toggleDropColumn(hospital, hospital.columns[1]!);
    expect(hospital.columns[1]!.drop).toBe(true);
  });
});

describe("validating names", () => {
  it("requires a valid and unique table name", () => {
    const schema = hospitalSchema();
    expect(tableNameError(schema, "", undefined)).toBeDefined();
    expect(tableNameError(schema, "Bad _name", undefined)).toBeDefined();
    expect(tableNameError(schema, "Inpatient", undefined)).toMatch(/unique/);
    expect(tableNameError(schema, "Diagnoses", undefined)).toMatch(/unique/);
    expect(tableNameError(schema, "Patient", "Patient")).toBeUndefined();
    expect(tableNameError(schema, "Doctor", undefined)).toBeUndefined();
  });

  it("requires a column name that is unique within the root table", () => {
    const patient = patientTable(hospitalSchema());
    expect(columnNameError(patient, "", undefined)).toBe("Name is required");
    expect(columnNameError(patient, "ward", undefined)).toMatch(/unique/);
    expect(columnNameError(patient, "ward", "ward")).toBeUndefined();
    expect(columnNameError(patient, "birthDate", undefined)).toBeUndefined();
  });
});

describe("inheritance across schemas", () => {
  it("only names another schema as the parent schema", () => {
    expect(toInheritSchemaName(SCHEMA_NAME, SCHEMA_NAME)).toBeUndefined();
    expect(toInheritSchemaName(null, SCHEMA_NAME)).toBeUndefined();
    expect(toInheritSchemaName("otherSchema", SCHEMA_NAME)).toBe("otherSchema");
  });

  it("treats a self qualified subclass as a local subclass", () => {
    const table: IEditorTable = {
      name: "Inpatient",
      inheritName: "Patient",
      inheritSchemaName: SCHEMA_NAME,
      columns: [],
    };
    expect(isCrossSchemaSubclass(table, SCHEMA_NAME)).toBe(false);
    expect(isRootTable(table, SCHEMA_NAME)).toBe(false);
    const schema = hospitalSchema();
    expect(findLocalRootTable(schema, table)).toBe(patientTable(schema));
  });

  it("never attaches a cross schema child to a same named local table", () => {
    expect(
      findLocalRootTable(hospitalSchema(), {
        name: "Doctor",
        inheritName: "Patient",
        inheritSchemaName: "otherSchema",
        columns: [],
      })
    ).toBeUndefined();
  });

  it("offers data tables and subclasses that are not deleted as parents", () => {
    const schema = hospitalSchema();
    schema.tables[0]!.drop = true;
    expect(extendableTableNames(schema.tables)).toEqual([
      "Patient",
      "Inpatient",
    ]);
  });

  it("offers the root table and sibling subclasses as subclass parents", () => {
    const root: IEditorTable = {
      name: "Patient",
      columns: [],
      subclasses: [
        { name: "Inpatient", inheritName: "Patient", columns: [] },
        { name: "IcuPatient", inheritName: "Inpatient", columns: [] },
      ],
    };
    const options = parentTableOptions(root, "IcuPatient");
    expect(options).toEqual(["Patient", "Inpatient"]);
    expect(resolveInheritName("Inpatient", options)).toBe("Inpatient");
    expect(resolveInheritName("Removed", options)).toBe("Patient");
    expect(resolveInheritName(undefined, options)).toBe("Patient");
  });
});

describe("describing a column", () => {
  it("shows the type with the referred table, the key and the constraints", () => {
    expect(
      columnBadges(
        column("hospital", "Patient", {
          key: 2,
          columnType: "REF_ARRAY",
          refSchemaName: "otherSchema",
          refTableName: "Hospital",
          required: "true",
          refLabel: "${name}",
        })
      )
    ).toEqual([
      { kind: "type", label: "ref array", value: "otherSchema.Hospital" },
      { kind: "key", label: "key 2" },
      { kind: "setting", label: "required" },
      { kind: "setting", label: "refLabel", value: "${name}" },
    ]);
  });

  it("calls key 1 the primary key, which is always required", () => {
    expect(
      columnBadges(column("id", "Patient", { key: 1, required: true }))
    ).toEqual([
      { kind: "type", label: "string" },
      { kind: "key", label: "primary key" },
    ]);
  });

  it("leaves out the schema of a table in the same schema", () => {
    expect(
      columnBadges(
        column("hospital", "Patient", {
          columnType: "REF",
          refSchemaName: SCHEMA_NAME,
          refTableName: "Hospital",
        }),
        SCHEMA_NAME
      )[0]
    ).toEqual({ kind: "type", label: "ref", value: "Hospital" });
  });

  it("shows a conditional required expression", () => {
    expect(
      columnBadges(column("ward", "Inpatient", { required: "age > 18" }))
    ).toEqual([
      { kind: "type", label: "string" },
      { kind: "setting", label: "required if", value: "age > 18" },
    ]);
  });
});

describe("refback candidates", () => {
  it("lists columns of the referred table and its parents that point back", () => {
    const schema = hospitalSchema();
    expect(refBackCandidates(schema.tables, "Inpatient", ["Hospital"])).toEqual(
      ["hospital"]
    );
    expect(refBackCandidates(schema.tables, "Patient", ["Doctor"])).toEqual([]);
  });
});

describe("parsing the locales setting", () => {
  it("falls back to english for a missing or broken setting", () => {
    expect(parseLocales(undefined)).toEqual(["en"]);
    expect(parseLocales("not json")).toEqual(["en"]);
    expect(parseLocales('["en","nl"]')).toEqual(["en", "nl"]);
  });
});

describe("saving only the changes", () => {
  const namesPerTable = (tables: IEditorTable[]) =>
    tables.map((table) => [table.name, table.columns.map((col) => col.name)]);

  it("sends nothing when nothing changed", () => {
    expect(toSaveTables(hospitalSchema(), hospitalSchema())).toEqual([]);
  });

  it("sends only the moved columns, with the table settings", () => {
    const loaded = hospitalSchema();
    const schema = hospitalSchema();
    const patient = patientTable(schema);
    moveColumn(patient, 3, 1);

    const tables = toSaveTables(schema, loaded);

    expect(namesPerTable(tables)).toEqual([
      ["Patient", ["name", "hospital"]],
      ["Inpatient", ["ward"]],
    ]);
    expect(tables[1]!.inheritName).toBe("Patient");
  });

  it("sends only the column whose label changed", () => {
    const loaded = hospitalSchema();
    const schema = hospitalSchema();
    patientTable(schema).columns[1]!.labels = [
      { locale: "en", value: "Full name" },
    ];

    expect(namesPerTable(toSaveTables(schema, loaded))).toEqual([
      ["Patient", ["name"]],
    ]);
  });

  it("sends a changed table without its unchanged columns", () => {
    const loaded = hospitalSchema();
    const schema = hospitalSchema();
    schema.tables[0]!.descriptions = [
      { locale: "en", value: "Where patients are treated" },
    ];

    expect(namesPerTable(toSaveTables(schema, loaded))).toEqual([
      ["Hospital", []],
    ]);
  });

  it("sends new and dropped columns and new tables in full", () => {
    const loaded = hospitalSchema();
    const schema = hospitalSchema();
    toggleDropColumn(schema.tables[0]!, schema.tables[0]!.columns[1]!);
    addTable(schema, {
      name: "Doctor",
      columns: [column("id", "Doctor", { oldName: undefined, key: 1 })],
    });

    const tables = toSaveTables(schema, loaded);

    expect(namesPerTable(tables)).toEqual([
      ["Hospital", ["city"]],
      ["Doctor", ["id"]],
    ]);
    expect(tables[0]!.columns[0]!.drop).toBe(true);
  });
});

describe("keeping the saved positions", () => {
  it("moves a column by reusing the positions it passes", () => {
    const schema = hospitalSchema();
    const patient = patientTable(schema);
    patient.columns.forEach((col, index) => (col.position = index * 10));

    moveColumn(patient, 3, 1);

    expect(patient.columns.map((col) => [col.name, col.position])).toEqual([
      ["id", 0],
      ["ward", 10],
      ["name", 20],
      ["hospital", 30],
    ]);
  });

  it("inserts a column in a gap without moving the others", () => {
    const schema = hospitalSchema();
    const hospital = schema.tables[0]!;
    hospital.columns[1]!.position = 5;

    insertColumn(hospital, 1, column("country", "Hospital"));

    expect(hospital.columns.map((col) => [col.name, col.position])).toEqual([
      ["name", 1],
      ["country", 2],
      ["city", 5],
    ]);
  });
});

const SYSTEM_COLUMNS = [
  "mg_draft",
  "mg_insertedBy",
  "mg_insertedOn",
  "mg_updatedBy",
  "mg_updatedOn",
  "mg_tableclass",
];

function withoutSystemColumns(form: { columns: { id: string }[] }) {
  return form.columns.filter((c) => !SYSTEM_COLUMNS.includes(c.id));
}

describe("previewing the form of a table", () => {
  it("builds the form from the current columns, including unsaved changes", () => {
    const schema = hospitalSchema();
    const patient = patientTable(schema);
    patient.columns.find((c) => c.name === "name")!.labels = [
      { locale: "en", value: "Full name" },
    ];
    patient.columns.find((c) => c.name === "hospital")!.drop = true;

    const form = toFormMetadata(schema, SCHEMA_NAME, "Patient")!;

    expect(form.id).toBe("Patient");
    expect(
      withoutSystemColumns(form).map((c) => [c.id, c.label, c.section])
    ).toEqual([
      ["mg_top_of_form", "_top", "mg_top_of_form"],
      ["id", "id", "mg_top_of_form"],
      ["name", "Full name", "mg_top_of_form"],
    ]);
  });

  it("points references at the referenced table", () => {
    const form = toFormMetadata(hospitalSchema(), SCHEMA_NAME, "Patient")!;

    expect(form.columns.find((c) => c.id === "hospital")).toMatchObject({
      columnType: "REF",
      refTableId: "Hospital",
      refSchemaId: SCHEMA_NAME,
      refLabelDefault: "${name}",
    });
  });

  it("labels references to another schema by that schema's keys", () => {
    const schema = hospitalSchema();
    patientTable(schema).columns.push(
      column("networks", "Patient", {
        columnType: "MULTISELECT",
        refSchemaName: "CatalogueOntologies",
        refTableName: "Networks",
      }),
      column("country", "Patient", {
        columnType: "SELECT",
        refSchemaName: "CatalogueOntologies",
        refTableName: "Countries",
      })
    );

    const form = toFormMetadata(schema, SCHEMA_NAME, "Patient", {
      CatalogueOntologies: [
        {
          name: "Networks",
          tableType: "DATA",
          columns: [column("code", "Networks", { key: 1 })],
        },
        { name: "Countries", tableType: "ONTOLOGIES", columns: [] },
      ],
    })!;

    expect(
      form.columns
        .filter((c) => c.refSchemaId === "CatalogueOntologies")
        .map((c) => [c.id, c.refTableId, c.refLabelDefault])
    ).toEqual([
      ["networks", "Networks", "${code}"],
      ["country", "Countries", "${name}"],
    ]);
  });

  it("labels references by key ids, following key references like the server", () => {
    const schema = hospitalSchema();
    addTable(schema, {
      name: "Doctor",
      columns: [
        column("hospital", "Doctor", {
          key: 1,
          columnType: "REF",
          refTableName: "Hospital",
        }),
        column("first name", "Doctor", { key: 1 }),
        column("last name", "Doctor", { key: 1 }),
      ],
    });
    patientTable(schema).columns.push(
      column("doctor", "Patient", { columnType: "REF", refTableName: "Doctor" })
    );
    schema.tables
      .find((table) => table.name === "Hospital")!
      .columns.push(
        column("head doctor", "Hospital", {
          columnType: "SELECT",
          refTableName: "Doctor",
        })
      );

    const patientForm = toFormMetadata(schema, SCHEMA_NAME, "Patient")!;
    const hospitalForm = toFormMetadata(schema, SCHEMA_NAME, "Hospital")!;

    expect(
      patientForm.columns.find((c) => c.id === "doctor")?.refLabelDefault
    ).toBe("${hospital.name} ${firstName} ${lastName}");
    expect(
      hospitalForm.columns.find((c) => c.id === "headDoctor")?.refLabelDefault
    ).toBe("${firstName} ${lastName}");
  });

  it("includes the system columns that expressions can use", () => {
    const schema = hospitalSchema();

    const patientIds = toFormMetadata(schema, SCHEMA_NAME, "Inpatient")!
      .columns.map((c) => c.id)
      .filter((id) => SYSTEM_COLUMNS.includes(id));
    const hospitalIds = toFormMetadata(schema, SCHEMA_NAME, "Hospital")!
      .columns.map((c) => c.id)
      .filter((id) => id.startsWith("mg_") && id !== "mg_top_of_form");

    expect(patientIds).toEqual(SYSTEM_COLUMNS);
    expect(hospitalIds).not.toContain("mg_tableclass");
  });

  it("lists the other schemas a table refers to", () => {
    const schema = hospitalSchema();
    patientTable(schema).columns.push(
      column("country", "Patient", {
        columnType: "SELECT",
        refSchemaName: "CatalogueOntologies",
        refTableName: "Countries",
      })
    );

    expect(otherSchemaNames(schema, SCHEMA_NAME, "Inpatient")).toEqual([
      "CatalogueOntologies",
    ]);
    expect(otherSchemaNames(schema, SCHEMA_NAME, "Hospital")).toEqual([]);
  });

  it("shows a subclass with the columns it inherits", () => {
    const form = toFormMetadata(hospitalSchema(), SCHEMA_NAME, "Inpatient")!;

    expect(
      withoutSystemColumns(form)
        .filter((c) => c.columnType !== "SECTION")
        .map((c) => [c.id, c.inherited])
    ).toEqual([
      ["id", true],
      ["name", true],
      ["hospital", true],
      ["ward", false],
    ]);
  });

  it("places columns in the section and heading above them", () => {
    const schema = hospitalSchema();
    const patient = patientTable(schema);
    patient.columns.splice(
      1,
      0,
      column("Admission details", "Patient", { columnType: "SECTION" }),
      column("Ward info", "Patient", { columnType: "HEADING" })
    );

    const form = toFormMetadata(schema, SCHEMA_NAME, "Patient")!;

    expect(
      withoutSystemColumns(form).map((c) => [c.id, c.section, c.heading])
    ).toEqual([
      ["mg_top_of_form", "mg_top_of_form", undefined],
      ["id", "mg_top_of_form", undefined],
      ["admissionDetails", "admissionDetails", undefined],
      ["wardInfo", "admissionDetails", "wardInfo"],
      ["name", "admissionDetails", "wardInfo"],
      ["hospital", "admissionDetails", "wardInfo"],
    ]);
  });
});
