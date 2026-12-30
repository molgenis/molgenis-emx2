export const sayHello = (name: string): string => {
  return `Hello ${name}`;
};

export {
  buildRecordDetailsQueryFields,
  buildRecordListQueryFields,
  extractExternalSchemas,
  extractKeyFromRecord,
  buildFilterFromKeysObject,
  getTableMetaData,
} from "./tableQuery";

export {
  COLUMN_ROW_DISPLAYS,
  COLUMN_LIST_DISPLAYS,
  COLUMN_DISPLAYS,
  isListDisplay,
} from "./types";

export type {
  ColumnDisplay,
  ColumnListDisplay,
  ColumnRowDisplay,
  IColumn,
  ISetting,
  ISchemaMetaData,
  ITableMetaData,
  KeyObject,
} from "./types";

export {
  fieldTypes,
  isArrayLikeDetail,
  isEmpty,
  isFileType,
  isReferenceType,
  isRefbackType,
  isSingleOntologyType,
  isSingleRefType,
  isMultiValuedType,
  isValueType,
} from "./fieldHelpers";

export { withBasePath } from "./basePath";
