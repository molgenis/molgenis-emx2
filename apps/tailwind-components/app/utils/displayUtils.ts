import type {
  ColumnRowDisplay,
  IColumn,
  IRow,
} from "../../../metadata-utils/src/types";
import { isFileValue, isListDisplay } from "../../../metadata-utils/src/types";

export interface ResolvedDisplay {
  titleColumn?: IColumn;
  subtitleColumn?: IColumn;
  descriptionColumn?: IColumn;
  detailColumns: IColumn[];
  logoColumn?: IColumn;
}

export const LABEL_COLUMN_ID = "__label";

export interface RowLabel {
  template: string;
  label: string;
}

const MAX_DETAIL_COLUMNS = 5;

export function resolveDisplay(
  allColumns: IColumn[],
  rowLabel?: RowLabel
): ResolvedDisplay {
  const labelColumn: IColumn | undefined = rowLabel && {
    id: LABEL_COLUMN_ID,
    label: rowLabel.label,
    columnType: "STRING",
  };
  const columns = allColumns.filter((column) => column.display !== "HIDDEN");
  if (
    columns.some((column) => column.display && !isListDisplay(column.display))
  ) {
    const withDisplay = (display: ColumnRowDisplay) =>
      columns.find((column) => column.display === display);
    return {
      titleColumn: withDisplay("TITLE") ?? labelColumn,
      subtitleColumn: withDisplay("SUBTITLE"),
      descriptionColumn: withDisplay("DESCRIPTION"),
      logoColumn: withDisplay("LOGO"),
      detailColumns: columns.filter((column) => column.display === "DETAIL"),
    };
  }
  const titleColumn = labelColumn ?? defaultTitleColumn(columns);
  const descriptionColumn = defaultDescriptionColumn(columns);
  return {
    titleColumn,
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
  subtitle?: IColumn;
  logoUrl?: string;
}

export function rowHeading(
  row: IRow,
  titleColumn?: IColumn,
  subtitleColumn?: IColumn,
  logoColumn?: IColumn
): RowHeading {
  const hasTitle = titleColumn && !isEmptyValue(row[titleColumn.id]);
  const hasSubtitle = subtitleColumn && !isEmptyValue(row[subtitleColumn.id]);
  const logo = logoColumn ? row[logoColumn.id] : undefined;
  const logoUrl = isFileValue(logo) ? logo.url : undefined;
  if (hasTitle) {
    return {
      title: titleColumn,
      subtitle: hasSubtitle ? subtitleColumn : undefined,
      logoUrl,
    };
  }
  return { title: hasSubtitle ? subtitleColumn : titleColumn, logoUrl };
}
