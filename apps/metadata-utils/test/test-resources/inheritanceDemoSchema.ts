import type {
  ColumnType,
  IColumn,
  ISchemaMetaData,
  ITableMetaData,
  TableType,
} from "../../src/types";

const schemaId = "InheritanceDemo";

type OwnColumn = [string, ColumnType, Partial<IColumn>?];

function table(
  name: string,
  tableType: TableType,
  parents: ITableMetaData[],
  own: OwnColumn[]
): ITableMetaData {
  const topOfForm: IColumn = {
    id: "mg_top_of_form",
    label: "_top",
    columnType: "SECTION",
    section: "mg_top_of_form",
    table: name,
  };
  const inherited = new Map(
    parents.flatMap((parent) =>
      parent.columns
        .filter((column) => column.id !== "mg_top_of_form")
        .map((column) => [column.id, { ...column, inherited: true }])
    )
  );
  return {
    id: name,
    schemaId,
    name,
    label: name,
    tableType,
    inheritNames: parents.map((parent) => parent.name),
    columns: [
      topOfForm,
      ...inherited.values(),
      ...own.map(([id, columnType, extra]) => ({
        id,
        label: id,
        columnType,
        table: name,
        section: "mg_top_of_form",
        inherited: false,
        ...extra,
      })),
    ],
  };
}

const subject = table(
  "Subject",
  "DATA",
  [],
  [
    ["subjectId", "STRING", { key: 1, required: "true" }],
    ["name", "STRING"],
    ["sex", "ENUM", { allowedValues: ["male", "female", "unknown"] }],
    [
      "diagnoses",
      "MODULE_ARRAY",
      {
        allowedValues: [
          "CockayneSyndrome",
          "XerodermaPigmentosum",
          "AdvancedCockayne",
        ],
      },
    ],
  ]
);
const clinicalSubject = table(
  "ClinicalSubject",
  "DATA",
  [subject],
  [
    ["clinicalCentreId", "STRING"],
    ["lastVisitDate", "DATE"],
  ]
);
const researchSubject = table(
  "ResearchSubject",
  "DATA",
  [subject],
  [
    ["biobanked", "BOOL"],
    ["consentFormId", "STRING"],
  ]
);
const clinicalResearchSubject = table(
  "ClinicalResearchSubject",
  "DATA",
  [clinicalSubject, researchSubject],
  [["trialEnrolment", "STRING"]]
);
const cockayne = table(
  "CockayneSyndrome",
  "MODULE",
  [subject],
  [
    ["ageOfDiagnosis", "INT"],
    ["weight", "DECIMAL"],
  ]
);
const xeroderma = table(
  "XerodermaPigmentosum",
  "MODULE",
  [subject],
  [
    ["skinSymptoms", "BOOL"],
    ["skinSeverity", "INT"],
  ]
);
const advancedCockayne = table(
  "AdvancedCockayne",
  "MODULE",
  [cockayne],
  [
    ["neuroDegradationScore", "INT"],
    ["assessmentDate", "DATE"],
  ]
);
const experiment = table(
  "Experiment",
  "DATA",
  [],
  [
    ["experimentId", "STRING", { key: 1, required: "true" }],
    ["experimentType", "MODULE"],
    ["runDate", "DATE"],
  ]
);
const rna = table(
  "RNA",
  "MODULE",
  [experiment],
  [
    ["rnaConcentration", "DECIMAL"],
    ["readCount", "INT"],
  ]
);
const dna = table(
  "DNA",
  "MODULE",
  [experiment],
  [
    ["sequencingPlatform", "STRING"],
    ["coverage", "INT"],
  ]
);

export const inheritanceDemoSchema: ISchemaMetaData = {
  id: schemaId,
  label: schemaId,
  tables: [
    advancedCockayne,
    clinicalResearchSubject,
    clinicalSubject,
    cockayne,
    dna,
    experiment,
    researchSubject,
    rna,
    subject,
    xeroderma,
  ],
};

export function demoTable(id: string): ITableMetaData {
  const found = inheritanceDemoSchema.tables.find((table) => table.id === id);
  if (!found) {
    throw new Error(`No table ${id} in the inheritance demo`);
  }
  return structuredClone(found);
}
