/**
 * Prefix a root path to a file in the app's public folder with the cdn url the
 * app is configured with, such as `/apps/catalogue/` for an app in the jar.
 * Without a cdn url the path is served from the root and stays as it is.
 */
export function withCdnURL(path: string, cdnURL?: string): string {
  return cdnURL ? cdnURL.replace(/\/+$/, "") + path : path;
}
