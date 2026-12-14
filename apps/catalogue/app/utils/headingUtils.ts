import type {
  ITableMetaData,
  ColumnMetadata,
} from "../../../metadata-utils/src/types";

export const toHeadings = (tableMetaData: ITableMetaData) => {
  return tableMetaData.columns.filter((column) =>
    ["HEADING", "SECTION"].includes(column.columnType)
  );
};

export const toSectionsMap = (tableMetaData: ITableMetaData) => {
  let currentSectionName = "DEFAULT_SECTION";
  let sections: Record<string, ColumnMetadata[]> = { DEFAULT_SECTION: [] };

  for (const column of tableMetaData.columns) {
    if (column.columnType === "HEADING") {
      currentSectionName = column.id;
      sections[currentSectionName] = [];
    } else {
      (sections[currentSectionName] ??= []).push(column);
    }
  }

  return sections;
};
