import fetchGraphql from "../../../tailwind-components/app/composables/fetchGraphql";
import {
  toCountsQuery,
  toVariableRows,
  type VariableRow,
  type VariableWithVariants,
} from "../utils/participantCounts";
import {
  toWhoConditions,
  type ParticipantFilters,
} from "../utils/participantFilters";

const VARIABLES_QUERY = `query variables($subsection: String) {
  Variable(
    filter: { subsections: { name: { equals: [$subsection] } } }
    orderby: { id: ASC }
  ) {
    id
    name
    label
    variants { id assessment_id { id } }
  }
}`;

/** The variables of a subsection, with the number of matching participants per assessment */
export async function fetchVariableRows(
  schema: string,
  subsection: string,
  filters: ParticipantFilters
): Promise<VariableRow[]> {
  const data = await fetchGraphql(schema, VARIABLES_QUERY, { subsection });
  const variables: VariableWithVariants[] = data.Variable ?? [];

  const countsQuery = toCountsQuery(variables);
  const counts = countsQuery
    ? await fetchGraphql(schema, countsQuery, {
        participants: toWhoConditions(filters),
      })
    : {};
  return toVariableRows(variables, counts);
}
