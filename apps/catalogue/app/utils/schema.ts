export function firstPathSegment(pathname: string): string {
  return pathname.split("/")[1] ?? "";
}

export function resolveSchema(
  isSpa: boolean,
  configSchema: string,
  pathname: string
): string {
  return isSpa ? firstPathSegment(pathname) : configSchema;
}
