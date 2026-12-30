import type {
  ISection,
  ISubsection,
} from "../../interfaces/generated/lifelines";

type SectionName = Pick<ISection, "name">;

export interface SectionGroup {
  name: string;
  subsections: string[];
}

/** A subsection can belong to several sections, and is then listed in each of them. */
export function groupBySection(
  sections: SectionName[],
  subsections: Pick<ISubsection, "name" | "sections">[]
): SectionGroup[] {
  return sections.map(({ name }) => ({
    name,
    subsections: subsections
      .filter((subsection) =>
        subsection.sections.some(
          (section: SectionName) => section.name === name
        )
      )
      .map((subsection) => subsection.name),
  }));
}
