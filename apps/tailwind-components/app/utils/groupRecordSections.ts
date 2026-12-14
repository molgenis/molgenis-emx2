import {
  isListDisplay,
  type columnValue,
  type IColumn,
  type IRow,
} from "../../../metadata-utils/src/types";
import type { RecordHeading, RecordSectionGroup } from "../../types/record";

const TOP_SECTION_ID = "mg_top_of_form";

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
    if (isEmptyValue(row[column.id])) {
      continue;
    }
    const field = {
      id: column.id,
      label: column.label,
      metadata: column,
      value: row[column.id],
    };
    if (isListDisplay(column.display)) {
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

function newSection(id: string, label: string): RecordSectionGroup {
  return {
    id,
    label: id === TOP_SECTION_ID ? null : label,
    fields: [],
    headings: [],
  };
}

function isEmptyValue(value: columnValue): boolean {
  if (value === null || value === undefined || value === "") {
    return true;
  }
  return Array.isArray(value) && value.length === 0;
}
