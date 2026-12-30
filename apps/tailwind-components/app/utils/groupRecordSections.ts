import {
  isColumnValueObject,
  isListDisplay,
  type ColumnDisplay,
  type IColumn,
  type IRow,
} from "../../../metadata-utils/src/types";
import type { RecordHeading, RecordSectionGroup } from "../../types/record";
import { isEmptyValue } from "./displayUtils";

const TOP_SECTION_ID = "mg_top_of_form";
const OWN_BLOCK_DISPLAYS: readonly ColumnDisplay[] = ["TABLE", "CARDS", "LIST"];

export function groupRecordSections(
  columns: IColumn[],
  row: IRow
): RecordSectionGroup[] {
  let section = newSection(TOP_SECTION_ID, "");
  const sections = [section];
  let heading: RecordHeading | undefined;

  for (const column of columns) {
    if (column.columnType === "SECTION") {
      section = newSection(column.id, column.label);
      sections.push(section);
      heading = undefined;
      continue;
    }
    if (column.columnType === "HEADING") {
      heading = { id: column.id, label: column.label, fields: [] };
      section.headings.push(heading);
      continue;
    }
    if (isEmptyField(column, row)) {
      continue;
    }
    const field = {
      id: column.id,
      label: column.label,
      metadata: column,
      value: row[column.id],
    };
    if (column.display && OWN_BLOCK_DISPLAYS.includes(column.display)) {
      section.headings.push({
        id: column.id,
        label: column.label,
        fields: [field],
      });
      heading = { id: `${column.id}-after`, label: "", fields: [] };
      section.headings.push(heading);
    } else if (heading) {
      heading.fields.push(field);
    } else {
      section.fields.push(field);
    }
  }

  return sections
    .map((section) => ({
      ...section,
      headings: section.headings.filter((h) => h.fields.length > 0),
    }))
    .filter(
      (section) => section.fields.length > 0 || section.headings.length > 0
    );
}

function isEmptyField(column: IColumn, row: IRow): boolean {
  const agg = row[`${column.id}_agg`];
  return isListDisplay(column.display) &&
    isColumnValueObject(agg) &&
    "count" in agg
    ? agg.count === 0
    : isEmptyValue(row[column.id]);
}

function newSection(id: string, label: string): RecordSectionGroup {
  return {
    id,
    label: id === TOP_SECTION_ID ? null : label,
    fields: [],
    headings: [],
  };
}
