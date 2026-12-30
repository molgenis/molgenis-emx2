import { getSchemaSegment, withBasePath } from "molgenis-components";

export function reportsApiUrl(format, query) {
  // the schema segment of the address is already URL-encoded
  const schemaPath = getSchemaSegment(window.location.pathname);
  // without a schema segment, keep the old relative path
  const base = schemaPath
    ? withBasePath(`/${schemaPath}/api/reports`)
    : "../api/reports";
  return `${base}/${format}?${query}`;
}
