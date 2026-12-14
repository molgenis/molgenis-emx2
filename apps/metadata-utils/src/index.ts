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

export type {
  ColumnMetadata,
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
  isRefbackType,
  isSingleOntologyType,
  isSingleRefType,
  isMultiValuedType,
  isValueType,
} from "./fieldHelpers";
