export const MIN_YEAR_OF_BIRTH = 1900;
export const MAX_YEAR_OF_BIRTH = 2050;

export const SUBCOHORTS = [
  { value: "subcohortgwas_group", label: "GWAS" },
  { value: "subcohortugli_group", label: "UGLI" },
  { value: "subcohortdeep_group", label: "DEEP" },
  { value: "subcohortdag3_group", label: "DAG3" },
];

export interface ParticipantFilters {
  ageAtBaseline: string[];
  ageAtSecondAssessment: string[];
  ageAtThirdAssessment: string[];
  yearOfBirth: [number, number];
  gender: string[];
  subcohorts: string[];
}

export type WhoCondition = Record<string, unknown>;

export function emptyParticipantFilters(): ParticipantFilters {
  return {
    ageAtBaseline: [],
    ageAtSecondAssessment: [],
    ageAtThirdAssessment: [],
    yearOfBirth: [MIN_YEAR_OF_BIRTH, MAX_YEAR_OF_BIRTH],
    gender: [],
    subcohorts: [],
  };
}

function hasOneOf(column: string, names: string[]): WhoCondition[] {
  return names.length > 0 ? [{ [column]: { name: { equals: names } } }] : [];
}

/** Participants match when they meet all conditions, with any of the selected options in each */
export function toWhoConditions(filters: ParticipantFilters): WhoCondition[] {
  const [from, to] = filters.yearOfBirth;
  const isYearLimited = from > MIN_YEAR_OF_BIRTH || to < MAX_YEAR_OF_BIRTH;
  return [
    ...hasOneOf("age_group_at_1a", filters.ageAtBaseline),
    ...hasOneOf("age_group_at_2a", filters.ageAtSecondAssessment),
    ...hasOneOf("age_group_at_3a", filters.ageAtThirdAssessment),
    ...(isYearLimited ? [{ year_of_birth: { between: [from, to] } }] : []),
    ...hasOneOf("gender_group", filters.gender),
    ...(filters.subcohorts.length > 0
      ? [
          {
            _or: filters.subcohorts.map((subcohort) => ({
              [subcohort]: { equals: true },
            })),
          },
        ]
      : []),
  ];
}
