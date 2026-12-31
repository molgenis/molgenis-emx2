import {
  MAX_YEAR_OF_BIRTH,
  MIN_YEAR_OF_BIRTH,
  type ParticipantFilters,
} from "./participantFilters";
import type { Cell, Selection } from "./selection";

export type SubmittableState = "Draft" | "Submitted";

export interface OrderForm {
  projectNumber: string;
  name: string;
  applicationForm: File | null;
}

/** A draft as it was last saved, to update it instead of creating a second order */
export interface SavedDraft extends OrderForm {
  orderNumber: string;
  creationDate: string;
  user: string;
  cells: Cell[];
}

interface OrderDetails extends OrderForm {
  orderNumber: string;
  state: SubmittableState;
  user: string;
  filters: ParticipantFilters;
  hiddenAssessmentIds: number[];
  creationDate: string;
  today: string;
  isUpdate: boolean;
}

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function toCells(selection: Selection): Cell[] {
  return Object.entries(selection).flatMap(([variableId, assessmentIds]) =>
    assessmentIds.map((assessmentId) => ({
      variableId: Number(variableId),
      assessmentId,
    }))
  );
}

/** The cells of the first list that are not in the second */
export function withoutCells(cells: Cell[], others: Cell[]): Cell[] {
  const toKey = (cell: Cell) => `${cell.variableId}-${cell.assessmentId}`;
  const otherKeys = new Set(others.map(toKey));
  return cells.filter((cell) => !otherKeys.has(toKey(cell)));
}

export function toOrderLines(orderNumber: string, cells: Cell[]) {
  return cells.map((cell) => ({ order: { orderNumber }, ...cell }));
}

export function toOrderRow({
  orderNumber,
  state,
  user,
  projectNumber,
  name,
  applicationForm,
  filters,
  hiddenAssessmentIds,
  creationDate,
  today,
  isUpdate,
}: OrderDetails) {
  const [from, to] = filters.yearOfBirth;
  return {
    orderNumber,
    state,
    user,
    email: EMAIL.test(user) ? user : null,
    projectNumber: projectNumber.trim() || null,
    name: name.trim() || null,
    applicationForm,
    creationDate,
    updateDate: isUpdate ? today : null,
    submissionDate: state === "Submitted" ? today : null,
    ageAtBaseline: filters.ageAtBaseline,
    ageAtSecondAssessment: filters.ageAtSecondAssessment,
    ageAtThirdAssessment: filters.ageAtThirdAssessment,
    yearOfBirthFrom: from > MIN_YEAR_OF_BIRTH ? from : null,
    yearOfBirthTo: to < MAX_YEAR_OF_BIRTH ? to : null,
    gender: filters.gender,
    subcohorts: filters.subcohorts,
    hiddenAssessments: hiddenAssessmentIds,
  };
}
