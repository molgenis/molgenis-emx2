import type { Link, LinkType, Menu, MgError } from "../../types/types";
import { LINK_TYPES } from "../../types/types";
import type { IColumn, ITableMetaData } from "../../../metadata-utils/src";
import type {
  columnValue,
  columnValueObject,
  fileValue,
  IRefColumn,
  IRow,
} from "../../../metadata-utils/src/types";
import { withBasePath } from "../../../metadata-utils/src/basePath";
import { executeExpression } from "../../../molgenis-components/src/components/forms/formUtils/formUtils";

export function getInitialFormValues(metadata: ITableMetaData) {
  return metadata.columns.reduce(
    (accum: Record<string, any>, column: IColumn) => {
      if (column.defaultValue !== undefined) {
        if (column.defaultValue.startsWith("=")) {
          try {
            accum[column.id] = executeExpression(
              `(${column.defaultValue.substr(1)})`,
              {},
              metadata
            );
          } catch (error) {
            console.error(
              `Default value expression failed for column ${column.id}: ${error}`
            );
          }
        } else if (column.columnType === "BOOL") {
          accum[column.id] = getBooleanValue(column.defaultValue);
        } else if (column.columnType === "ENUM_ARRAY") {
          accum[column.id] = splitCsvString(column.defaultValue);
        } else {
          accum[column.id] = column.defaultValue;
        }
      }
      return accum;
    },
    {}
  );
}

function getBooleanValue(value: any): boolean | undefined {
  if (value === "TRUE" || value === "true" || value === true) {
    return true;
  } else if (value === "FALSE" || value === "false" || value === false) {
    return false;
  } else {
    return undefined;
  }
}

export function getOntologyArrayValues(val: any): string[] {
  return Array.isArray(val)
    ? val
        .filter((value: columnValueObject) => value)
        .map((value: columnValueObject) => value["name"] as string)
    : [];
}

export function assertStringValue(
  value: columnValue
): string | undefined | null {
  if (typeof value !== "string" && value !== null && value !== undefined) {
    throw new Error(`Expected a string value, but got ${typeof value}`);
  }
  return value;
}

export function assertString(
  value: unknown,
  name: string = "value"
): asserts value is string {
  if (typeof value !== "string") {
    throw new Error(`Expected ${name} to be a string, but got ${typeof value}`);
  }
}

export function toStringValue(value: unknown, name?: string): string {
  assertString(value, name);
  return value;
}

export function assertNumberValue(
  value: columnValue
): number | undefined | null {
  if (typeof value === "string") {
    const num = Number(value);
    if (isNaN(num)) {
      throw new Error(`Expected a number value, but got ${typeof value}`);
    }
    return num;
  }

  if (typeof value !== "number" && value !== null && value !== undefined) {
    throw new Error(`Expected a number value, but got ${typeof value}`);
  }
  return value;
}

export function assertBooleanValue(
  value: columnValue
): boolean | undefined | null {
  if (typeof value !== "boolean" && value !== null && value !== undefined) {
    throw new Error(`Expected a boolean value, but got ${typeof value}`);
  }
  return value;
}

export function assertRowValue(value: columnValue): IRow | undefined | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    throw new Error(`Expected an object value, but got ${typeof value}`);
  }
  return value;
}

export function assertTableValue(
  value: columnValue
): IRow[] | undefined | null {
  if (value === null || value === undefined) {
    return value;
  }
  if (!Array.isArray(value)) {
    throw new Error(`Expected an array value, but got ${typeof value}`);
  }
  value.forEach(assertRowValue);
  return value as IRow[];
}

export function assertFileValue(
  value: columnValue
): fileValue | undefined | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    throw new Error(`Expected an object value, but got ${typeof value}`);
  }
  // allow empty objects to be treated as undefined file values :S
  if (isEmptyObject(value)) {
    return undefined;
  }
  if (!("filename" in value) || typeof value.filename !== "string") {
    throw new Error(`Expected an object with a string 'filename' property`);
  }
  return value as fileValue;
}

export function assertListValue(
  value: columnValue
): columnValue[] | undefined | null {
  if (value === null || value === undefined) {
    return value;
  }
  if (!Array.isArray(value)) {
    throw new Error(`Expected an array value, but got ${typeof value}`);
  }
  return value as columnValue[];
}

export function assertRefColumn(column: IColumn): asserts column is IRefColumn {
  if (
    !(
      column.refTableId &&
      typeof column.refTableId === "string" &&
      column.refSchemaId &&
      typeof column.refSchemaId === "string"
    )
  ) {
    throw new Error("Column is not a valid reference column");
  }
}

export function assertRefColumnValue(
  column: columnValue
): asserts column is IRow {
  if (
    column == null ||
    Array.isArray(column) ||
    typeof column !== "object" ||
    Object.getPrototypeOf(column) !== Object.prototype
  ) {
    throw new Error("Value is not a valid reference column value");
  }
}

export function assertMenu(menu: unknown): asserts menu is Menu {
  if (!Array.isArray(menu)) {
    throw new Error(`Expected menu to be an array, but got ${typeof menu}`);
  }
  menu.forEach((item, index) => {
    if (typeof item.label !== "string") {
      throw new Error(
        `Expected menu item at index ${index} to have a string 'label' property`
      );
    }
    if (typeof item.location !== "string") {
      throw new Error(
        `Expected menu item at index ${index} to have a string 'location' property`
      );
    }
    if (item.role && typeof item.role !== "string") {
      throw new Error(
        `Expected menu item at index ${index} to have a string 'role' property`
      );
    }
    if (item.linkType !== undefined && !isLinkType(item.linkType)) {
      throw new Error(
        `Expected menu item at index ${index} to have a 'linkType' of ${LINK_TYPES.join(
          ", "
        )}`
      );
    }
    if (item.key && typeof item.key !== "string") {
      throw new Error(
        `Expected menu item at index ${index} to have a string 'key' property`
      );
    }
    if (item.submenu && item.submenu && !Array.isArray(item.submenu)) {
      throw new Error(
        `Expected menu item at index ${index} to have an array 'submenu' property`
      );
    }
    if (item.submenu) {
      assertMenu(item.submenu);
    }
  });
}

export function toRefColumn(column: IColumn): IRefColumn {
  assertRefColumn(column);
  return column;
}

export function toRefColumnValue(column: columnValue): IRow {
  assertRefColumnValue(column);
  return column;
}

function isEmptyObject(column: columnValue) {
  return (
    column &&
    typeof column === "object" &&
    !Array.isArray(column) &&
    Object.keys(column).length === 0
  );
}

export function isMgError(error: unknown): error is MgError {
  return (
    typeof error === "object" &&
    error !== null &&
    "message" in error &&
    typeof (error as any).message === "string" &&
    "statusCode" in error &&
    typeof (error as any).statusCode === "number" &&
    "data" in error &&
    typeof (error as any).data === "object" &&
    (error as any).data !== null &&
    "errors" in (error as any).data &&
    Array.isArray((error as any).data.errors) &&
    (error as any).data.errors.every(
      (err: any) =>
        typeof err === "object" &&
        err !== null &&
        "message" in err &&
        typeof err.message === "string"
    )
  );
}

export function isError(error: unknown): error is Error {
  return error instanceof Error;
}

function isLinkType(value: unknown): value is LinkType {
  return LINK_TYPES.includes(value as LinkType);
}

/** Returns the link's linkType, or "spaLink" when it is absent or not a known link type */
export function resolveLinkType(link: { linkType?: unknown }): LinkType {
  return isLinkType(link.linkType) ? link.linkType : "spaLink";
}

const SAFE_EXTERNAL_PROTOCOLS = new Set(["http:", "https:", "mailto:"]);

/**
 * Returns true when the url is absolute and uses an allowed protocol.
 * Rejects executable urls such as `javascript:` or `data:` that would run
 * in the visiting user's session when the link is clicked.
 */
export function isSafeExternalUrl(url: string): boolean {
  try {
    return SAFE_EXTERNAL_PROTOCOLS.has(new URL(url.trim()).protocol);
  } catch {
    return false;
  }
}

/**
 * Resolves a link to the href to navigate to.
 * - spaLink: returned as is, it is a route inside the ui app
 * - internalPageLink: leading slashes are removed and the '/' prefixed,
 * - externalLink: returned as is when it uses a safe protocol
 * Returns undefined when the link must not be navigated to.
 */
export function resolveLinkLocation(link: Link): string | undefined {
  switch (resolveLinkType(link)) {
    case "externalLink":
      return isSafeExternalUrl(link.location)
        ? link.location.trim()
        : undefined;
    case "internalPageLink": {
      return withBasePath("/" + link.location.trim().replace(/^[/\\]+/, ""));
    }
    default:
      return link.location;
  }
}

export function isLink(value: unknown): value is Link {
  return (
    typeof value === "object" &&
    value !== null &&
    "location" in value &&
    typeof (value as Link).location === "string" &&
    ((value as Link).linkType === undefined ||
      isLinkType((value as Link).linkType))
  );
}

export function parseLinkSetting(linkSetting: string): Link {
  const linkSettingObject = JSON.parse(linkSetting);
  return {
    location: linkSettingObject.location,
    linkType: resolveLinkType(linkSettingObject),
  };
}

export function getIntInput(inputValue?: string | number | null) {
  if ((typeof inputValue !== "number" && !inputValue) || inputValue === "-") {
    return inputValue;
  } else {
    const numericValue =
      typeof inputValue === "string" ? Number.parseInt(inputValue) : inputValue;
    return numericValue;
  }
}

function splitCsvString(value: string): string[] {
  const parts: string[] = [];
  let inQuotes = false;
  let current = "";
  for (const char of value) {
    if (char === "," && !inQuotes) {
      parts.push(current);
      current = "";
    } else {
      if (char === '"') inQuotes = !inQuotes;
      current += char;
    }
  }
  parts.push(current);
  return parts
    .map((part) =>
      part
        .trim()
        .replace(/^"(.*)"$/s, "$1")
        .trim()
    )
    .filter((part) => part !== "");
}
