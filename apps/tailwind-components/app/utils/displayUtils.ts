import type {
  ColumnRowDisplay,
  IColumn,
  IRow,
} from "../../../metadata-utils/src/types";
import { isFileValue, isListDisplay } from "../../../metadata-utils/src/types";
import {
  isMultiValuedType,
  isSingleOntologyType,
  isSingleRefType,
} from "../../../metadata-utils/src/fieldHelpers";

export interface ResolvedDisplay extends ITitle {
  subtitleColumn?: IColumn;
  descriptionColumn?: IColumn;
  detailColumns: IColumn[];
  logoColumn?: IColumn;
}

export interface ITitle {
  titleTemplate: string;
  titleHeader: string;
}

const MAX_DETAIL_COLUMNS = 5;

export function resolveDisplay(
  allColumns: IColumn[],
  fallbackTitle: ITitle
): ResolvedDisplay {
  const columns = allColumns.filter((column) => column.display !== "HIDDEN");
  const title = titleOfColumns(columns) ?? fallbackTitle;
  if (
    columns.some((column) => column.display && !isListDisplay(column.display))
  ) {
    const withDisplay = (display: ColumnRowDisplay) =>
      columns.find((column) => column.display === display);
    return {
      ...title,
      subtitleColumn: withDisplay("SUBTITLE"),
      descriptionColumn: withDisplay("DESCRIPTION"),
      logoColumn: withDisplay("LOGO"),
      detailColumns: columns.filter((column) => column.display === "DETAIL"),
    };
  }
  const descriptionColumn = defaultDescriptionColumn(columns);
  return {
    ...title,
    descriptionColumn,
    detailColumns: defaultDetailColumns(
      columns,
      new Set(descriptionColumn ? [descriptionColumn.id] : [])
    ),
  };
}

export function titleOfColumns(columns: IColumn[]): ITitle | undefined {
  const column = columns.find((column) => column.display === "TITLE");
  const template = column && columnTemplate(column);
  return column && template
    ? { titleTemplate: template, titleHeader: column.label || column.id }
    : undefined;
}

// A column of many values has no single title text, so the row label stays the title.
function columnTemplate(column: IColumn): string | undefined {
  const type = column.columnType;
  if (isMultiValuedType(type)) return undefined;
  if (isSingleRefType(type) || isSingleOntologyType(type)) {
    const refLabel = column.refLabel ?? column.refLabelDefault;
    return refLabel?.replace(
      /\$\{\s*([^}]+?)\s*\}/g,
      (_, path) => "${" + column.id + "." + path + "}"
    );
  }
  return "${" + column.id + "}";
}

function defaultDescriptionColumn(columns: IColumn[]): IColumn | undefined {
  return columns.find((column) => column.columnType === "TEXT");
}

function defaultDetailColumns(
  columns: IColumn[],
  usedColumnIds: Set<string>
): IColumn[] {
  return columns
    .filter(
      (column) =>
        !column.key &&
        column.columnType !== "HEADING" &&
        column.columnType !== "SECTION" &&
        !column.id.startsWith("mg_") &&
        !usedColumnIds.has(column.id)
    )
    .slice(0, MAX_DETAIL_COLUMNS);
}

export function isEmptyValue(value: unknown): boolean {
  return (
    value == null || value === "" || (Array.isArray(value) && !value.length)
  );
}

export interface RowHeading {
  template: string;
  subtitle?: IColumn;
  logoUrl?: string;
}

// Unlike columnValueToString, an empty or missing value gives "", never another field of the row.
export function titleText(row: IRow, template: string): string {
  const keys = Object.keys(row);
  const values = keys.map((key) => row[key] ?? "");
  try {
    return String(
      new Function(...keys, "return `" + template + "`;")(...values)
    );
  } catch {
    return "";
  }
}

export function rowHeading(
  row: IRow,
  template: string,
  subtitleColumn?: IColumn,
  logoColumn?: IColumn
): RowHeading {
  const hasSubtitle = subtitleColumn && !isEmptyValue(row[subtitleColumn.id]);
  const logo = logoColumn ? row[logoColumn.id] : undefined;
  const logoUrl = isFileValue(logo) ? logo.url : undefined;
  const subtitleTemplate =
    subtitleColumn && hasSubtitle ? columnTemplate(subtitleColumn) : undefined;
  if (titleText(row, template) === "" && subtitleTemplate) {
    return { template: subtitleTemplate, logoUrl };
  }
  return {
    template,
    subtitle: hasSubtitle ? subtitleColumn : undefined,
    logoUrl,
  };
}
