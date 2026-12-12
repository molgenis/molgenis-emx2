import type {
  Count,
  CountFunction,
  ICell,
  IFacetOption,
  IFacetSelection,
  IGridVariable,
  ITopic,
} from "../../../types/variableGrid";
import { variableKey } from "./rows";

export interface IFakeParticipant {
  sex: string;
  subpopulation: string;
  ageGroups: Record<string, string>;
  cells: ICell[];
  weight?: number;
}
export interface IFakeFixture {
  participants: IFakeParticipant[];
  threshold: number;
}

function matches(p: IFakeParticipant, s: IFacetSelection): boolean {
  if (s.sex.length && !s.sex.includes(p.sex)) return false;
  if (s.subpopulations.length && !s.subpopulations.includes(p.subpopulation)) {
    return false;
  }
  if (s.ageGroup?.groups.length) {
    const group = p.ageGroups[s.ageGroup.at];
    if (group === undefined || !s.ageGroup.groups.includes(group)) return false;
  }
  return true;
}

export function fakeCountFunction(fixture: IFakeFixture): CountFunction {
  const toCount = (n: number): Exclude<Count, { kind: "noData" }> =>
    n < fixture.threshold ? { kind: "belowThreshold" } : { kind: "count", n };

  return async (selection) => {
    await new Promise((resolve) => setTimeout(resolve));
    const chosen = fixture.participants.filter((p) => matches(p, selection));
    const perCell = new Map<string, Map<string, number>>();
    const perEvent = new Map<string, number>();
    for (const p of chosen) {
      const weight = p.weight ?? 1;
      for (const event of new Set(p.cells.map((c) => c.collectionEvent))) {
        perEvent.set(event, (perEvent.get(event) ?? 0) + weight);
      }
      for (const { variable, collectionEvent } of p.cells) {
        const row =
          perCell.get(variableKey(variable)) ?? new Map<string, number>();
        row.set(collectionEvent, (row.get(collectionEvent) ?? 0) + weight);
        perCell.set(variableKey(variable), row);
      }
    }
    const cells = new Map(
      [...perCell].map(([variable, row]) => [
        variable,
        new Map([...row].map(([event, n]) => [event, toCount(n)])),
      ])
    );
    return {
      total: toCount(chosen.reduce((n, p) => n + (p.weight ?? 1), 0)),
      cells,
      events: new Map([...perEvent].map(([event, n]) => [event, toCount(n)])),
    };
  };
}

export interface IShopFixture {
  variables: IGridVariable[];
  topics: ITopic[];
  collectionEvents: string[];
  sex: IFacetOption[];
  subpopulations: IFacetOption[];
  ageGroups: IFacetOption[];
  ageGroupEvents: string[];
  countFunction: CountFunction;
}

const SEX: IFacetOption[] = [
  {
    name: "female",
    label: "Female",
    ontologyTermURI: "https://example.org/terms/female",
  },
  { name: "male", label: "Male" },
];
const SUBPOPULATIONS: IFacetOption[] = [
  { name: "GWAS" },
  { name: "UGLI", ontologyTermURI: "https://example.org/cohorts/ugli" },
  { name: "DEEP" },
  { name: "DAG3" },
];
const AGE_GROUPS: IFacetOption[] = [
  { name: "18-29" },
  { name: "30-39" },
  { name: "40-49" },
  { name: "50+" },
];

const SMALL_EVENTS = ["1A", "1B", "2A", "2B", "3A"];
const SMALL_AGE_EVENTS = ["1A", "2A", "3A"];

const SMALL_TOPICS: ITopic[] = [
  {
    name: "Health",
    definition: "Measures of physical health.",
    ontologyTermURI: "https://example.org/topics/health",
  },
  { name: "Body measures", parent: { name: "Health" } },
  {
    name: "Heart health",
    parent: { name: "Health" },
    ontologyTermURI: "https://example.org/topics/heart",
  },
  { name: "Lifestyle" },
  { name: "Diet", parent: { name: "Lifestyle" } },
  { name: "Smoking", parent: { name: "Lifestyle" } },
  { name: "Mental health" },
];

interface ISmallVariable {
  name: string;
  table: string;
  topics: string[];
  events: string[];
  percent: number;
  parentVariable?: { name: string; label: string };
  permittedValues?: { value: string; label: string }[];
}

const all = SMALL_EVENTS;
const SMALL_LABELS: Record<string, string> = {
  height: "Body height",
  weight: "Body weight",
  bmi: "Body mass index",
  waist: "Waist circumference",
  bp_1: "Blood pressure measurement 1",
  bp_2: "Blood pressure measurement 2",
  bp_3: "Blood pressure measurement 3",
  ecg_lead_i: "ECG lead I",
  ecg_lead_ii: "ECG lead II",
  ecg_lead_iii: "ECG lead III",
  energy_fruit: "Energy intake from fruit",
  energy_bread: "Energy intake from bread",
  energy_dairy: "Energy intake from dairy",
  ecg_rhythm: "ECG rhythm",
  grip_strength: "Hand grip strength",
  lung_volume: "Lung volume",
  cholesterol: "Total cholesterol",
  glucose: "Fasting glucose",
};
const humanLabel = (name: string) => {
  const text = name.replaceAll("_", " ");
  return text.charAt(0).toUpperCase() + text.slice(1);
};
const SMALL_VARIABLES: ISmallVariable[] = [
  {
    name: "height",
    table: "Core",
    topics: ["Body measures"],
    events: all,
    percent: 90,
  },
  {
    name: "weight",
    table: "Core",
    topics: ["Body measures"],
    events: all,
    percent: 90,
  },
  {
    name: "bmi",
    table: "Core",
    topics: ["Body measures", "Heart health"],
    events: all,
    percent: 85,
    permittedValues: [
      { value: "1", label: "Underweight" },
      { value: "2", label: "Healthy weight" },
      { value: "3", label: "Overweight" },
    ],
  },
  {
    name: "waist",
    table: "Core",
    topics: ["Body measures"],
    events: ["1A", "2A"],
    percent: 60,
  },
  ...[1, 2, 3].map((n, k) => ({
    name: `bp_${n}`,
    table: "Core",
    topics: ["Heart health"],
    events: k < 2 ? all : ["1A", "1B", "2A"],
    percent: 80 - k * 5,
    parentVariable: { name: "blood_pressure", label: "Blood pressure" },
  })),
  ...["I", "II", "III"].map((lead) => ({
    name: `ecg_lead_${lead.toLowerCase()}`,
    table: "Core",
    topics: ["Heart health"],
    events: ["2A", "3A"],
    percent: 8,
    parentVariable: { name: "ecg_lead", label: "ECG lead" },
  })),
  {
    name: "ecg_rhythm",
    table: "Core",
    topics: ["Heart health"],
    events: ["2A", "3A"],
    percent: 6,
  },
  {
    name: "grip_strength",
    table: "Core",
    topics: ["Body measures"],
    events: ["2A", "2B", "3A"],
    percent: 50,
  },
  {
    name: "lung_volume",
    table: "Core",
    topics: ["Health"],
    events: ["1A", "3A"],
    percent: 4,
  },
  {
    name: "cholesterol",
    table: "Core",
    topics: ["Health", "Heart health"],
    events: ["1A", "2A", "3A"],
    percent: 75,
  },
  {
    name: "glucose",
    table: "Core",
    topics: ["Health"],
    events: ["1A", "2A", "3A"],
    percent: 75,
  },
  {
    name: "smoking_status",
    table: "Questionnaire",
    topics: ["Smoking"],
    events: all,
    percent: 95,
    permittedValues: [
      { value: "0", label: "Never" },
      { value: "1", label: "Former" },
      { value: "2", label: "Current" },
    ],
  },
  {
    name: "cigarettes_per_day",
    table: "Questionnaire",
    topics: ["Smoking"],
    events: ["1A", "2A", "3A"],
    percent: 25,
  },
  {
    name: "years_smoked",
    table: "Questionnaire",
    topics: ["Smoking"],
    events: ["1A", "2A"],
    percent: 5,
  },
  {
    name: "fruit_servings",
    table: "Questionnaire",
    topics: ["Diet"],
    events: all,
    percent: 90,
  },
  {
    name: "vegetable_servings",
    table: "Questionnaire",
    topics: ["Diet"],
    events: all,
    percent: 90,
  },
  ...["fruit", "bread", "dairy"].map((food) => ({
    name: `energy_${food}`,
    table: "Questionnaire",
    topics: ["Diet"],
    events: all,
    percent: 85,
    parentVariable: { name: "energy_intake", label: "Energy intake" },
  })),
  {
    name: "coffee_cups",
    table: "Questionnaire",
    topics: ["Diet"],
    events: ["1A", "1B", "2B"],
    percent: 70,
  },
  {
    name: "alcohol_units",
    table: "Questionnaire",
    topics: ["Diet", "Lifestyle"],
    events: ["1A", "2A", "3A"],
    percent: 65,
  },
  {
    name: "physical_activity",
    table: "Questionnaire",
    topics: ["Lifestyle"],
    events: all,
    percent: 85,
  },
  {
    name: "sleep_hours",
    table: "Questionnaire",
    topics: ["Lifestyle"],
    events: ["1B", "2B", "3A"],
    percent: 80,
  },
  {
    name: "stress_score",
    table: "Questionnaire",
    topics: ["Mental health"],
    events: ["1B", "2B"],
    percent: 70,
  },
  {
    name: "anxiety_score",
    table: "Questionnaire",
    topics: ["Mental health"],
    events: ["2B", "3A"],
    percent: 60,
  },
  {
    name: "depression_score",
    table: "Questionnaire",
    topics: ["Mental health"],
    events: ["2B", "3A"],
    percent: 60,
  },
  {
    name: "life_satisfaction",
    table: "Questionnaire",
    topics: ["Mental health"],
    events: ["3A"],
    percent: 55,
  },
  {
    name: "income_band",
    table: "Questionnaire",
    topics: [],
    events: ["1A", "3A"],
    percent: 50,
  },
  {
    name: "education_level",
    table: "Questionnaire",
    topics: [],
    events: ["1A"],
    percent: 95,
  },
  {
    name: "family_history_heart",
    table: "Questionnaire",
    topics: ["Heart health"],
    events: ["1A"],
    percent: 90,
  },
  {
    name: "medication_count",
    table: "Questionnaire",
    topics: ["Health"],
    events: ["1A", "2A", "3A"],
    percent: 45,
  },
  {
    name: "never_collected",
    table: "Questionnaire",
    topics: ["Health"],
    events: [],
    percent: 0,
  },
];

const PARTICIPANTS = 240;
const LARGE_COHORT = 166_761;

function smallParticipants(): IFakeParticipant[] {
  return Array.from({ length: PARTICIPANTS }, (_, p) => ({
    ...(p === 0 && { weight: LARGE_COHORT }),
    sex: SEX[p % 2]!.name,
    subpopulation: SUBPOPULATIONS[(p * 3 + 1) % 4]!.name,
    ageGroups: Object.fromEntries(
      SMALL_AGE_EVENTS.map((event, e) => [
        event,
        AGE_GROUPS[(p + e * 2 + (p >> 2)) % 4]!.name,
      ])
    ),
    cells: SMALL_VARIABLES.flatMap((v, i) =>
      v.events
        .filter((event, e) => (p * 31 + i * 17 + e * 7) % 100 < v.percent)
        .map((collectionEvent) => ({
          variable: { table: v.table, name: v.name },
          collectionEvent,
        }))
    ),
  }));
}

export function smallShopFixture(threshold: number): IShopFixture {
  return {
    variables: SMALL_VARIABLES.map((v) => ({
      table: { name: v.table },
      name: v.name,
      label: SMALL_LABELS[v.name] ?? humanLabel(v.name),
      description: `Invented description of ${v.name.replaceAll("_", " ")}.`,
      originalLanguageDescription: `Verzonnen omschrijving van ${v.name.replaceAll(
        "_",
        " "
      )}.`,
      keywords: v.topics.map((name) => ({ name })),
      instruments: [{ name: `${v.table} instrument` }],
      ...(v.permittedValues && { permittedValues: v.permittedValues }),
      ...(v.parentVariable && { parentVariable: v.parentVariable }),
    })),
    topics: SMALL_TOPICS,
    collectionEvents: SMALL_EVENTS,
    sex: SEX,
    subpopulations: SUBPOPULATIONS,
    ageGroups: AGE_GROUPS,
    ageGroupEvents: SMALL_AGE_EVENTS,
    countFunction: fakeCountFunction({
      participants: smallParticipants(),
      threshold,
    }),
  };
}

const GENERATED_TOTAL = 1500;
const eventParticipants = (j: number) => 1000 + ((j * 37) % 500);

function selectionShare(selection: IFacetSelection, events: string[]): number {
  const share = (chosen: number, of: number) => (chosen ? chosen / of : 1);
  const ageIndex = events.indexOf(selection.ageGroup?.at ?? "");
  return (
    share(selection.sex.length, SEX.length) *
    share(selection.subpopulations.length, SUBPOPULATIONS.length) *
    share(selection.ageGroup?.groups.length ?? 0, AGE_GROUPS.length) *
    (selection.ageGroup ? 1 - 0.03 * Math.max(ageIndex, 0) : 1)
  );
}

const PARENT_LABELS = [
  "ECG lead",
  "Blood pressure measurement",
  "Energy intake",
  "Lung function trial",
  "Grip strength trial",
];

function generatedParent(
  i: number,
  topic: number
): { name: string; label: string; part: number } | undefined {
  const round = Math.floor(i / 50);
  const block = round % 3;
  const parent = (suffix: string) => ({
    name: `parent_${topic}${suffix}`,
    label: PARENT_LABELS[(topic + block) % PARENT_LABELS.length]!,
    part: Math.floor(round / 3) + 1,
  });
  if (topic === 51) return parent("");
  if (topic === 1 || topic === 21) {
    return block < 2 ? parent(block === 0 ? "a" : "b") : undefined;
  }
  if (topic === 11 || topic === 31 || topic === 41) {
    return block === 0 ? parent("") : undefined;
  }
  return undefined;
}

export function generatedShopFixture(
  threshold: number,
  size = 37_000,
  eventCount = 26
): IShopFixture {
  const events = Array.from({ length: eventCount }, (_, i) => `E${i + 1}`);
  const topics: ITopic[] = [
    ...Array.from({ length: 10 }, (_, i) => ({
      name: `Area ${i + 1}`,
      ...(i % 3 === 0 && {
        ontologyTermURI: `https://example.org/topics/area-${i + 1}`,
      }),
    })),
    { name: "Area 11" },
    ...Array.from({ length: 50 }, (_, i) => ({
      name: `Topic ${i + 1}`,
      parent: { name: `Area ${Math.floor(i / 5) + 1}` },
      ...(i % 7 === 0 && {
        ontologyTermURI: `https://example.org/topics/topic-${i + 1}`,
      }),
    })),
    { name: "Topic 51", parent: { name: "Area 11" } },
  ];
  const variables: IGridVariable[] = Array.from({ length: size }, (_, i) => {
    const lone = i % 370 === 1;
    const topic = lone ? 51 : (i % 50) + 1;
    const parent = generatedParent(i, topic);
    return {
      table: { name: "Generated" },
      name: `var${i + 1}`,
      label: parent ? `${parent.label} ${parent.part}` : `Variable ${i + 1}`,
      keywords: [{ name: `Topic ${topic}` }],
      ...(parent && {
        parentVariable: { name: parent.name, label: parent.label },
      }),
    };
  });
  const base = variables.map((v, i) =>
    events.flatMap((event, j): [string, number][] =>
      (i + j) % 7 === 0 ? [] : [[event, 20 + ((i * j) % 900)]]
    )
  );
  const toCount = (n: number): Exclude<Count, { kind: "noData" }> =>
    n < threshold ? { kind: "belowThreshold" } : { kind: "count", n };

  const countFunction: CountFunction = async (selection) => {
    await new Promise((resolve) => setTimeout(resolve));
    const share = selectionShare(selection, events);
    const cells = new Map(
      variables.map((v, i) => [
        variableKey({ table: v.table.name, name: v.name }),
        new Map(
          base[i]!.map(([event, n]): [string, Count] => [
            event,
            toCount(Math.round(n * share)),
          ])
        ),
      ])
    );
    const eventTotals = new Map(
      events.map((event, j): [string, Exclude<Count, { kind: "noData" }>] => [
        event,
        toCount(Math.round(eventParticipants(j) * share)),
      ])
    );
    return {
      total: toCount(Math.round(GENERATED_TOTAL * share)),
      cells,
      events: eventTotals,
    };
  };

  return {
    variables,
    topics,
    collectionEvents: events,
    sex: SEX,
    subpopulations: SUBPOPULATIONS,
    ageGroups: AGE_GROUPS,
    ageGroupEvents: events.slice(0, 3),
    countFunction,
  };
}
