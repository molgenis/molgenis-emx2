import type { IVariable, IVariant } from "../../interfaces/generated/lifelines";

export interface VariableWithVariants
  extends Pick<IVariable, "id" | "name" | "label"> {
  variants?: Pick<IVariant, "id" | "assessment_id">[];
}

export interface VariableRow {
  id: number;
  name: string;
  label?: string;
  /** Number of participants by assessment id, without the assessments that do not have the variable */
  counts: Record<number, number>;
}

export type CountsByAlias = Record<string, { count: number }>;

function variantIdsByAssessment(
  variable: VariableWithVariants
): Map<number, number[]> {
  const result = new Map<number, number[]>();
  for (const variant of variable.variants ?? []) {
    const assessmentId = variant.assessment_id.id;
    result.set(assessmentId, [...(result.get(assessmentId) ?? []), variant.id]);
  }
  return result;
}

function toAlias(variantIds: number[]): string {
  return `variants_${[...variantIds].sort((a, b) => a - b).join("_")}`;
}

/**
 * Counts all variants of a variable in an assessment with one filter, because a participant can
 * have several of them and would be counted more than once in a sum of the counts per variant.
 */
export function toCountsQuery(
  variables: VariableWithVariants[]
): string | undefined {
  const variantIdsByAlias = new Map<string, number[]>();
  for (const variable of variables) {
    for (const variantIds of variantIdsByAssessment(variable).values()) {
      variantIdsByAlias.set(toAlias(variantIds), variantIds);
    }
  }
  if (variantIdsByAlias.size === 0) {
    return undefined;
  }

  const counts = [...variantIdsByAlias].map(([alias, variantIds]) => {
    const variants = `{ id: { equals: [${variantIds.join(", ")}] } }`;
    return `${alias}: Who_agg(filter: { variants: ${variants}, _and: $participants }) { count }`;
  });
  return `query counts($participants: [WhoFilter]) { ${counts.join("\n")} }`;
}

export function toVariableRows(
  variables: VariableWithVariants[],
  countsByAlias: CountsByAlias
): VariableRow[] {
  return variables.map((variable) => {
    const counts: Record<number, number> = {};
    for (const [assessmentId, variantIds] of variantIdsByAssessment(variable)) {
      counts[assessmentId] = countsByAlias[toAlias(variantIds)]?.count ?? 0;
    }
    return {
      id: variable.id,
      name: variable.name,
      label: variable.label,
      counts,
    };
  });
}
