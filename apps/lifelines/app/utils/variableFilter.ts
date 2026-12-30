export interface SectionSelection {
  type: "section" | "subsection";
  name: string;
}

export type VariableFilter = Record<string, unknown>;

function toSectionCondition({ type, name }: SectionSelection): VariableFilter {
  const hasName = { name: { equals: [name] } };
  return {
    subsections: type === "section" ? { sections: hasName } : hasName,
  };
}

/** Escapes the wildcards of SQL LIKE, so that for example an underscore only matches an underscore */
function escapeWildcards(word: string): string {
  return word.replace(/[\\%_]/g, "\\$&");
}

function toWordCondition(word: string): VariableFilter {
  const matches = { like: [escapeWildcards(word)] };
  return {
    _or: [
      { name: matches },
      { label: matches },
      { definition_en: matches },
      { definition_nl: matches },
      { subvariables: { name: matches } },
      { subvariables: { label: matches } },
      { variants: { name: matches } },
    ],
  };
}

/** Variables match when they are in the selected section, and have each word of the search in any of the searched columns */
export function toVariableFilter(
  section: SectionSelection | null,
  search: string
): VariableFilter {
  const words = search.split(/\s+/).filter(Boolean);
  return {
    _and: [
      ...(section ? [toSectionCondition(section)] : []),
      ...words.map(toWordCondition),
    ],
  };
}
