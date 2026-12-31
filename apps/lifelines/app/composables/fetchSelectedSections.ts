import fetchGraphql from "../../../tailwind-components/app/composables/fetchGraphql";
import {
  groupSelection,
  type SelectedSection,
  type Selection,
} from "../utils/selection";

const SELECTED_VARIABLES_QUERY = `query selectedVariables($ids: [Int]) {
  Variable(filter: { id: { equals: $ids } }, orderby: { id: ASC }) {
    id
    name
    label
    subsections { name sections { name } }
  }
  Assessment(orderby: { id: ASC }) { id name }
}`;

/** The selected variables with their assessments, per section and subsection */
export async function fetchSelectedSections(
  schema: string,
  selection: Selection
): Promise<SelectedSection[]> {
  const ids = Object.keys(selection).map(Number);
  if (ids.length === 0) {
    return [];
  }
  const data = await fetchGraphql(schema, SELECTED_VARIABLES_QUERY, { ids });
  return groupSelection(selection, data.Variable ?? [], data.Assessment ?? []);
}
