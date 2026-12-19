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

export interface ResolvedDisplay {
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

export function resolveDisplay(allColumns: IColumn[]): ResolvedDisplay {
  const columns = allColumns.filter((column) => column.display !== "HIDDEN");
  if (
    columns.some((column) => column.display && !isListDisplay(column.display))
  ) {
    const withDisplay = (display: ColumnRowDisplay) =>
      columns.find((column) => column.display === display);
    return {
      subtitleColumn: withDisplay("SUBTITLE"),
      descriptionColumn: withDisplay("DESCRIPTION"),
      logoColumn: withDisplay("LOGO"),
      detailColumns: columns.filter((column) => column.display === "DETAIL"),
    };
  }
  const descriptionColumn = defaultDescriptionColumn(columns);
  return {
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
    return (
      refLabel &&
      "${__fill(" + column.id + ", " + JSON.stringify(refLabel) + ")}"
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
  title: string;
  subtitle?: IColumn;
  logoUrl?: string;
}

// Every name reads from the row, so a missing or empty value fills in as "", never as another field or a global.
export function titleText(row: unknown, template: string): string {
  if (!row || typeof row !== "object") return "";
  const fields = new Proxy(row as Record<string, unknown>, {
    has: (_, key) => typeof key === "string" && !key.startsWith("__"),
    get: (target, key) =>
      typeof key === "string" ? target[key] ?? "" : undefined,
  });
  try {
    return new Function(
      "fields",
      "__tag",
      "__fill",
      "__row",
      "with (fields) { return __tag`" + template + "`; }"
    )(fields, emptyForNull, titleText, row).trim();
  } catch {
    return "";
  }
}

// Each row takes the first template that gives it text.
export function firstTemplate(templates: (string | undefined)[]): string {
  const given = templates.filter((template): template is string => !!template);
  return given.length > 1
    ? "${" +
        given
          .map((template) => "__fill(__row, " + JSON.stringify(template) + ")")
          .join(" || ") +
        "}"
    : given[0] ?? "";
}

function emptyForNull(strings: TemplateStringsArray, ...values: unknown[]) {
  return String.raw(strings, ...values.map((value) => value ?? ""));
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
  const title = titleText(row, template);
  const subtitleTemplate =
    subtitleColumn && hasSubtitle && !title
      ? columnTemplate(subtitleColumn)
      : undefined;
  if (subtitleTemplate) {
    return { title: titleText(row, subtitleTemplate), logoUrl };
  }
  return {
    title,
    subtitle: hasSubtitle ? subtitleColumn : undefined,
    logoUrl,
  };
}
