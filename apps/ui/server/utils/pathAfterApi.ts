import { createError } from "h3";

function refuse(): never {
  throw createError({
    statusCode: 400,
    statusMessage: "A path with a parent segment is not allowed.",
  });
}

function hasParentSegment(path: string): boolean {
  return path.split("/").some((segment) => {
    try {
      return decodeURIComponent(segment).split(/[\\/]/).includes("..");
    } catch {
      return true;
    }
  });
}

export function pathAfterApi(
  requestPath: string,
  segmentsBeforeApi: number
): string {
  const queryStart = requestPath.indexOf("?");
  const path = queryStart < 0 ? requestPath : requestPath.slice(0, queryStart);
  const query = queryStart < 0 ? "" : requestPath.slice(queryStart);
  if (hasParentSegment(path)) {
    refuse();
  }
  return (
    path
      .split("/")
      .slice(2 + segmentsBeforeApi)
      .join("/") + query
  );
}
