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

export { COLUMN_ROLES, COLUMN_DISPLAYS } from "./types";

export type {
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
