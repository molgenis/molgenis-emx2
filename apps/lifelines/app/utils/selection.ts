import type {
  IAssessment,
  ISection,
  ISubsection,
  IVariable,
} from "../../interfaces/generated/lifelines";

/** Selected assessment ids by variable id */
export type Selection = Record<number, number[]>;

export interface Cell {
  variableId: number;
  assessmentId: number;
}

export interface SelectableVariable
  extends Pick<IVariable, "id" | "name" | "label"> {
  subsections?: (Pick<ISubsection, "name"> & {
    sections: Pick<ISection, "name">[];
  })[];
}

export interface SelectedVariable {
  id: number;
  label: string;
  assessments: string[];
}

export interface SelectedSection {
  name: string;
  subsections: { name: string; variables: SelectedVariable[] }[];
}

const NO_SECTION = "Other";

export function areAllSelected(selection: Selection, cells: Cell[]): boolean {
  return (
    cells.length > 0 &&
    cells.every(({ variableId, assessmentId }) =>
      selection[variableId]?.includes(assessmentId)
    )
  );
}

/** Deselects the cells when all of them are selected, and else selects all of them */
export function toggleCells(selection: Selection, cells: Cell[]): Selection {
  const isDeselect = areAllSelected(selection, cells);
  const result = { ...selection };
  for (const { variableId, assessmentId } of cells) {
    const others = (result[variableId] ?? []).filter(
      (id) => id !== assessmentId
    );
    const assessmentIds = isDeselect ? others : [...others, assessmentId];
    if (assessmentIds.length > 0) {
      result[variableId] = assessmentIds;
    } else {
      delete result[variableId];
    }
  }
  return result;
}

function byName(a: { name: string }, b: { name: string }) {
  return a.name.localeCompare(b.name);
}

/** A variable can belong to several subsections and sections, and is then listed in each of them. */
export function groupSelection(
  selection: Selection,
  variables: SelectableVariable[],
  assessments: Pick<IAssessment, "id" | "name">[]
): SelectedSection[] {
  const sections = new Map<string, Map<string, SelectedVariable[]>>();

  function add(section: string, subsection: string, item: SelectedVariable) {
    const subsections = sections.get(section) ?? new Map();
    subsections.set(subsection, [...(subsections.get(subsection) ?? []), item]);
    sections.set(section, subsections);
  }

  for (const { id, name, label, subsections } of variables) {
    const selectedIds = selection[id];
    if (!selectedIds) continue;
    const item = {
      id,
      label: label || name,
      assessments: assessments
        .filter((assessment) => selectedIds.includes(assessment.id))
        .map((assessment) => assessment.name),
    };
    if (!subsections?.length) {
      add(NO_SECTION, NO_SECTION, item);
    }
    for (const subsection of subsections ?? []) {
      for (const section of subsection.sections) {
        add(section.name, subsection.name, item);
      }
    }
  }

  return [...sections]
    .map(([name, subsections]) => ({
      name,
      subsections: [...subsections]
        .map(([name, variables]) => ({ name, variables }))
        .sort(byName),
    }))
    .sort(byName);
}
