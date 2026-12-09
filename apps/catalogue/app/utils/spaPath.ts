export const SPA_APP_NAME = "catalogue";

interface ISpaPath {
  /** The path the app is served at, such as `/myCatalogue/catalogue/`. */
  basePath: string;
  /** The schema in the path, or null when served from `/apps/catalogue/`. */
  schema: string | null;
}

/**
 * Read where the single page app is served from a path such as
 * `/<schema>/catalogue/all/collections`. Returns null for a path of
 * another app.
 */
export function parseSpaPath(pathname: string): ISpaPath | null {
  const segments = pathname.split("/").filter((segment) => segment.length > 0);
  if (segments.length < 2 || segments[1] !== SPA_APP_NAME) {
    return null;
  }
  const prefix = segments[0]!;
  return {
    basePath: `/${prefix}/${SPA_APP_NAME}/`,
    schema: prefix === "apps" ? null : decodeURIComponent(prefix),
  };
}
