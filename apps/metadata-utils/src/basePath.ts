declare global {
  interface Window {
    MOLGENIS_BASE_PATH?: string;
  }
}

const BASE_PATH_PLACEHOLDER = "{basePath}";

/**
 * The path that EMX2 is served from, such as "/a/b", or "" at the root.
 * The backend sets window.MOLGENIS_BASE_PATH in every index.html. It is absent in dev servers,
 * in tests and while rendering on the server.
 */
export function getBasePath(): string {
  if (typeof window === "undefined") {
    return "";
  }
  // an element with this id also ends up on window
  const basePath: unknown = window.MOLGENIS_BASE_PATH;
  return typeof basePath === "string" ? basePath : "";
}

/** Puts the base path before a URL that starts with a single "/". Other URLs stay as they are. */
export function withBasePath(path: string): string {
  return path.startsWith("/") && !path.startsWith("//")
    ? getBasePath() + path
    : path;
}

/** Takes the base path off the start of a location pathname. */
export function withoutBasePath(pathname: string): string {
  const basePath = getBasePath();
  if (
    basePath &&
    (pathname === basePath || pathname.startsWith(basePath + "/"))
  ) {
    return pathname.slice(basePath.length) || "/";
  }
  return pathname;
}

/** The first part of a location pathname below the base path: the schema id, still URL-encoded. */
export function getSchemaSegment(pathname: string): string {
  return withoutBasePath(pathname).split("/")[1] ?? "";
}

/** Replaces {basePath} in a stored link with the base path, or with nothing at the root. */
export function fillInBasePath(link: string): string {
  return link.replaceAll(BASE_PATH_PLACEHOLDER, getBasePath());
}
