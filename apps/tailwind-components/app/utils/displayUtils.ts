import type {
  ColumnRowDisplay,
  IColumn,
  IRow,
} from "../../../metadata-utils/src/types";
import { isFileValue, isListDisplay } from "../../../metadata-utils/src/types";
import { columnValueToString } from "./columnValueToString";

export interface ResolvedDisplay {
  titleColumn?: IColumn;
  rowLabel?: RowLabel;
  subtitleColumn?: IColumn;
  descriptionColumn?: IColumn;
  detailColumns: IColumn[];
  logoColumn?: IColumn;
}

export interface RowLabel {
  template: string;
  label: string;
}

const MAX_DETAIL_COLUMNS = 5;

export function resolveDisplay(
  allColumns: IColumn[],
  rowLabel?: RowLabel
): ResolvedDisplay {
  const columns = allColumns.filter((column) => column.display !== "HIDDEN");
  if (
    columns.some((column) => column.display && !isListDisplay(column.display))
  ) {
    const withDisplay = (display: ColumnRowDisplay) =>
      columns.find((column) => column.display === display);
    const titleColumn = withDisplay("TITLE");
    return {
      titleColumn,
      rowLabel: titleColumn ? undefined : rowLabel,
      subtitleColumn: withDisplay("SUBTITLE"),
      descriptionColumn: withDisplay("DESCRIPTION"),
      logoColumn: withDisplay("LOGO"),
      detailColumns: columns.filter((column) => column.display === "DETAIL"),
    };
  }
  const titleColumn = rowLabel ? undefined : defaultTitleColumn(columns);
  const descriptionColumn = defaultDescriptionColumn(columns);
  return {
    titleColumn,
    rowLabel,
    descriptionColumn,
    detailColumns: defaultDetailColumns(
      columns,
      new Set(
        [titleColumn, descriptionColumn].flatMap((column) =>
          column ? [column.id] : []
        )
      )
    ),
  };
}

function defaultTitleColumn(columns: IColumn[]): IColumn | undefined {
  const keyColumns = columns.filter((column) => column.key === 1);
  return keyColumns.length === 1 ? keyColumns[0] : undefined;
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

export function plainValue(row: IRow, column?: IColumn): string {
  const value = column ? row[column.id] : undefined;
  return typeof value === "object" || value == null ? "" : String(value);
}

export function isEmptyValue(value: unknown): boolean {
  return (
    value == null || value === "" || (Array.isArray(value) && !value.length)
  );
}

export interface RowHeading {
  title?: IColumn;
  template?: string;
  subtitle?: IColumn;
  logoUrl?: string;
}

export function titleText(row: IRow, heading: RowHeading): string {
  return heading.template
    ? columnValueToString(row, heading.template) ?? ""
    : plainValue(row, heading.title);
}

export function rowHeading(
  row: IRow,
  titleColumn?: IColumn,
  template?: string,
  subtitleColumn?: IColumn,
  logoColumn?: IColumn
): RowHeading {
  const title = { title: titleColumn, template };
  const hasTitle = template
    ? titleText(row, title) !== ""
    : titleColumn && !isEmptyValue(row[titleColumn.id]);
  const hasSubtitle = subtitleColumn && !isEmptyValue(row[subtitleColumn.id]);
  const logo = logoColumn ? row[logoColumn.id] : undefined;
  const logoUrl = isFileValue(logo) ? logo.url : undefined;
  if (hasTitle) {
    return {
      ...title,
      subtitle: hasSubtitle ? subtitleColumn : undefined,
      logoUrl,
    };
  }
  return hasSubtitle
    ? { title: subtitleColumn, logoUrl }
    : { ...title, logoUrl };
}
