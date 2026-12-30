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
import type { VariableFilter } from "../utils/variableFilter";

const VARIABLES_QUERY = `query variables($filter: VariableFilter) {
  Variable(filter: $filter, orderby: { id: ASC }) {
    id
    name
    label
    variants { id assessment_id { id } }
  }
}`;

/** The variables that match the filter, with the number of matching participants per assessment */
export async function fetchVariableRows(
  schema: string,
  variableFilter: VariableFilter,
  participantFilters: ParticipantFilters
): Promise<VariableRow[]> {
  const data = await fetchGraphql(schema, VARIABLES_QUERY, {
    filter: variableFilter,
  });
  const variables: VariableWithVariants[] = data.Variable ?? [];

  const countsQuery = toCountsQuery(variables);
  const counts = countsQuery
    ? await fetchGraphql(schema, countsQuery, {
        participants: toWhoConditions(participantFilters),
      })
    : {};
  return toVariableRows(variables, counts);
}
